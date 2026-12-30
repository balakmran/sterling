package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Reading javac's lines, class files and the kept findings, also from many threads at once. */
class CompileFindingsTest {
  @TempDir Path dir;

  @Test
  void aDiagnosticOnAWindowsPathKeepsItsDriveLetter() {
    var diagnostic =
        JavacDiagnostic.parse("C:\\work\\src\\A.java:12: error: [NullAway] deref of x")
            .orElseThrow();

    assertThat(diagnostic.path()).isEqualTo("C:\\work\\src\\A.java");
    assertThat(diagnostic.line()).isEqualTo(12);
    assertThat(diagnostic.error()).isTrue();
    assertThat(diagnostic.key()).isEqualTo("NullAway");
    assertThat(diagnostic.message()).isEqualTo("deref of x");
  }

  @Test
  void javacsGermanJapaneseAndChineseWordsAreRecognised() {
    assertThat(error("/a/A.java:1: Warnung: [removal] veraltet")).isFalse();
    assertThat(error("/a/A.java:1: Fehler: Symbol nicht gefunden")).isTrue();
    assertThat(error("/a/A.java:1: \u8b66\u544a: [removal] x")).isFalse();
    assertThat(error("/a/A.java:1: \u30a8\u30e9\u30fc: x")).isTrue();
    assertThat(error("/a/A.java:1: \u9519\u8bef: x")).isTrue();
    assertThat(
            JavacDiagnostic.parse("/a/A.java:1: Warnung: [removal] veraltet").orElseThrow().key())
        .isEqualTo("removal");
  }

  private static boolean error(String line) {
    return JavacDiagnostic.parse(line).orElseThrow().error();
  }

  @Test
  void theToolComesFromTheKey() {
    assertThat(tool("/a/A.java:1: warning: [removal] old() is gone")).isEqualTo("javac");
    assertThat(tool("/a/A.java:1: warning: [this-escape] leaks")).isEqualTo("javac");
    assertThat(tool("/a/A.java:1: error: cannot find symbol")).isEqualTo("javac");
    assertThat(tool("/a/A.java:1: error: [NullAway] deref")).isEqualTo("NullAway");
    assertThat(tool("/a/A.java:1: error: [RequireExplicitNullMarking] mark it"))
        .isEqualTo("NullAway");
    assertThat(tool("/a/A.java:1: error: [DeadException] unthrown")).isEqualTo("ErrorProne");
  }

  private static String tool(String line) {
    return JavacDiagnostic.parse(line).orElseThrow().tool();
  }

  @Test
  void linesThatStartNoDiagnosticAreSkipped() {
    assertThat(JavacDiagnostic.parse("    Old.gone();")).isEmpty();
    assertThat(JavacDiagnostic.parse("error: warnings found and -Werror specified")).isEmpty();
    assertThat(JavacDiagnostic.parse("warning: [options] source value 8 is obsolete")).isEmpty();
  }

  @Test
  void aMessageWithAUnicodeLineSeparatorIsReadWhole() {
    for (String separator : List.of("\u2028", "\u2029", "\u0085")) {
      String message = "deref of f(\"" + separator + "\")";
      var diagnostic = JavacDiagnostic.parse("/a/A.java:1: error: [NullAway] " + message);

      assertThat(diagnostic.orElseThrow().key()).isEqualTo("NullAway");
      assertThat(diagnostic.orElseThrow().message()).isEqualTo(message);
    }
  }

  @Test
  void aNumberTooLargeForALineIsntADiagnostic() {
    assertThat(JavacDiagnostic.parse("/a/A.java:999999999: error: x").orElseThrow().line())
        .isEqualTo(999_999_999);
    assertThat(JavacDiagnostic.parse("/a/A.java:9999999999: error: x")).isEmpty();
  }

  @Test
  void aFindingSurvivesARowWithTabsAndNulls() {
    var finding =
        new FileFinding("javac", null, "error", "src/A.java", 3, "a\tb\\c\nd", ":compileJava");

    assertThat(FileFinding.fromRow(finding.toRow())).isEqualTo(finding);
    assertThat(finding.toRow()).doesNotContain("\n");
  }

  @Test
  void aFieldEndingInALoneBackslashIsReadAsItIs() {
    String row = "javac\t\\N\terror\tA.java\t3\tends with \\\ttask";

    assertThat(FileFinding.fromRow(row).message()).isEqualTo("ends with \\");
  }

  @Test
  void findingsAreWrittenSortedInADirectoryTheWriteCreates() throws IOException {
    Path file = dir.resolve("new/deeper/findings.tsv");
    var late = new FileFinding("javac", null, "error", "B.java", 1, "m", ":c");
    var early = new FileFinding("javac", null, "error", "A.java", 1, "m", ":c");

    FileFinding.write(file, List.of(late, early));

    assertThat(FileFinding.read(file)).containsExactly(early, late);
  }

  @Test
  void aClassFileNamesItsSourceInItsPackage() throws IOException {
    byte[] bytes;
    try (var in = CompileFindingsTest.class.getResourceAsStream("CompileFindingsTest.class")) {
      bytes = in.readAllBytes();
    }

    assertThat(ClassFiles.sourcePath(bytes))
        .contains("dev/balakmran/sterling/internal/CompileFindingsTest.java");
    assertThat(ClassFiles.sourcePath(new byte[] {1, 2, 3})).isEmpty();
  }

  @Test
  @DisabledOnOs(value = OS.WINDOWS, disabledReason = "A symbolic link needs a privilege there")
  void processorOutputPrintedThroughALinkIsFoundOnceItExistsAndKeptRelative() throws IOException {
    Path module = Files.createDirectories(dir.resolve("module"));
    Path linked = Files.createSymbolicLink(dir.resolve("linked"), module);
    Path run = Files.createDirectories(dir.resolve("run"));
    Path out = Files.createFile(run.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(),
            linked.resolve("build/generated"),
            linked,
            out,
            true,
            ":compileJava",
            GeneratedPaths.DEFAULT);

    // Another task's line, before the processor made its directory.
    listener.onOutput(module.resolve("other/B.java") + ":1: warning: [removal] b\n");
    Path generated = Files.createDirectories(module.resolve("build/generated/app"));
    Files.writeString(generated.resolve("Gen.java"), "class Gen {}");
    listener.onOutput(generated.resolve("Gen.java") + ":3: warning: [removal] gone\n");

    assertThat(FileFinding.read(out))
        .containsExactly(
            new FileFinding(
                "javac",
                "removal",
                "error",
                "build/generated/app/Gen.java",
                3,
                "gone",
                ":compileJava"));
  }

  @Test
  void aListenerKeepsEachSeverityAsJavacPrintedItWhenWarningsAreNotErrors() throws IOException {
    Path source = Files.writeString(dir.resolve("A.java"), "class A {}").toAbsolutePath();
    Path out = Files.createFile(dir.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(source), null, dir, out, false, ":compileJava", GeneratedPaths.DEFAULT);

    listener.onOutput(
        "not a diagnostic\n"
            + source
            + ":1: warning: [removal] old\n"
            + source
            + ":2: error: [NullAway] deref\n");

    assertThat(FileFinding.read(out))
        .extracting(FileFinding::line, FileFinding::severity)
        .containsExactly(Tuple.tuple(1, "warning"), Tuple.tuple(2, "error"));
  }

  @Test
  void aListenerWritesNothingForLinesThatAreNoDiagnosticsOfItsSources() throws IOException {
    Path source = Files.writeString(dir.resolve("A.java"), "class A {}").toAbsolutePath();
    Path out = Files.createFile(dir.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(source), null, dir, out, false, ":compileJava", GeneratedPaths.DEFAULT);

    listener.onOutput("    Old.gone();\n" + dir.resolve("Other.java") + ":1: warning: [x] y\n");

    assertThat(out).isEmptyFile();
  }

  @Test
  void generatedCodesWarningsAreLeftOutAndItsErrorsKept() throws IOException {
    Path generated = Files.createDirectories(dir.resolve("build/generated/sources"));
    Path source = Files.writeString(generated.resolve("G.java"), "class G {}").toAbsolutePath();
    Path out = Files.createFile(dir.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(source), null, dir, out, false, ":compileJava", GeneratedPaths.DEFAULT);

    listener.onOutput(source + ":1: warning: [removal] old\n" + source + ":2: error: [x] bad\n");

    assertThat(FileFinding.read(out))
        .extracting(FileFinding::file, FileFinding::line, FileFinding::severity)
        .containsExactly(Tuple.tuple("build/generated/sources/G.java", 2, "error"));
  }

  @Test
  void processorOutputPrintedUnderItsDirectoryAsGivenIsFoundWithoutResolvingLinks()
      throws IOException {
    Path generated = dir.resolve("build/generated/app").toAbsolutePath();
    Path out = Files.createFile(dir.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(), generated, dir, out, false, ":compileJava", GeneratedPaths.DEFAULT);

    // Neither file exists: a path printed under the directory needs no lookup.
    listener.onOutput(
        generated.resolve("Gen.java")
            + ":4: warning: [removal] old\n"
            + generated.resolve("Gen.java")
            + ":5: error: [x] bad\n");

    assertThat(FileFinding.read(out))
        .extracting(FileFinding::file, FileFinding::line, FileFinding::severity)
        .containsExactly(Tuple.tuple("build/generated/app/Gen.java", 5, "error"));
  }

  @Test
  void anOutputDirectoryThatDoesntExistYetFindsNoProcessorSource() throws IOException {
    Path out = Files.createFile(dir.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(),
            dir.resolve("never/made"),
            dir,
            out,
            true,
            ":compileJava",
            GeneratedPaths.DEFAULT);

    listener.onOutput(dir.resolve("elsewhere/B.java") + ":1: error: [x] bad\n");

    assertThat(out).isEmptyFile();
  }

  @Test
  @DisabledOnOs(value = OS.WINDOWS, disabledReason = "A symbolic link needs a privilege there")
  void aSourcePrintedThroughALinkIsFoundByItsRealPath() throws IOException {
    Path module = Files.createDirectories(dir.resolve("module"));
    Path linked = Files.createSymbolicLink(dir.resolve("linked"), module);
    Files.writeString(module.resolve("A.java"), "class A {}");
    Path out = Files.createFile(dir.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(linked.resolve("A.java")),
            null,
            linked,
            out,
            false,
            ":compileJava",
            GeneratedPaths.DEFAULT);

    listener.onOutput(module.resolve("A.java") + ":6: warning: [removal] old\n");
    listener.onOutput(module.resolve("A.java") + ":7: warning: [removal] again\n");

    assertThat(FileFinding.read(out))
        .extracting(FileFinding::file, FileFinding::line)
        .containsExactly(Tuple.tuple("A.java", 6), Tuple.tuple("A.java", 7));
  }

  private static final FileFinding KEPT =
      new FileFinding("javac", "removal", "warning", "A.java", 1, "m", ":c");
  private static final FileFinding REPLACED =
      new FileFinding("ErrorProne", "X", "warning", "B.java", 2, "m", ":c");
  private static final FileFinding FAILED =
      new FileFinding("javac", null, "error", "B.java", 5, "missing", ":c");

  // The last compile's findings, both sources, and a failed compile with these arguments.
  private Path failedCompile(String lastArguments, String runArguments) throws IOException {
    Path state = Files.createDirectories(dir.resolve("state"));
    Files.writeString(dir.resolve("A.java"), "class A {}");
    Files.writeString(dir.resolve("B.java"), "class B {}");
    FileFinding.write(state.resolve(CompileFindings.FINDINGS), List.of(KEPT, REPLACED));
    Files.writeString(state.resolve(CompileFindings.ARGUMENTS), lastArguments);
    assertThat(CompileFindings.current(state, dir, List.of())).containsExactly(KEPT, REPLACED);

    Path run = Files.createDirectories(state.resolve(CompileFindings.RUN));
    FileFinding.write(run.resolve(CompileFindings.DIAGNOSTICS), List.of(FAILED));
    Files.writeString(run.resolve(CompileFindings.ARGUMENTS), runArguments);
    return state;
  }

  @Test
  void aFailedCompilesFindingsReplaceOnlyTheirFilesFindings() throws IOException {
    Path state = failedCompile("same", "same");

    assertThat(CompileFindings.current(state, dir, List.of()))
        .containsExactlyInAnyOrder(KEPT, FAILED);
  }

  @Test
  void aFailedCompileWithOtherArgumentsReplacesEveryFinding() throws IOException {
    Path state = failedCompile("lenient", "strict");

    assertThat(CompileFindings.current(state, dir, List.of())).containsExactly(FAILED);
  }

  @Test
  void aDeletedSourcesFindingsGoWhileACompileFails() throws IOException {
    Path state = failedCompile("same", "same");
    Files.delete(dir.resolve("A.java"));

    assertThat(CompileFindings.current(state, dir, List.of())).containsExactly(FAILED);
  }

  @Test
  void theArgumentsHashIsTheSameInAnotherCheckout() {
    Path one = dir.resolve("one");
    Path two = dir.resolve("other/two");
    // The root's directory is outside the project's, and the second checkout writes \.
    String backslashed = two.toString().replace('/', '\\');

    String here =
        CompileFindings.arguments(
            List.of("-Xplugin:x " + one + "/app/x.jar", "-Apath=" + one + "/config/p.txt"),
            one.resolve("app"),
            one);
    String there =
        CompileFindings.arguments(
            List.of(
                "-Xplugin:x " + two + "/app/x.jar", "-Apath=" + backslashed + "\\config\\p.txt"),
            two.resolve("app"),
            two);

    assertThat(here).isEqualTo(there);
    assertThat(CompileFindings.arguments(List.of("-Werror"), one.resolve("app"), one))
        .isNotEqualTo(here);
  }

  @Test
  void linesFromManyThreadsAreWrittenWholeAndNoneOnceTheCompileFinished() throws Exception {
    Path source =
        Files.writeString(dir.resolve("A.java"), "class A {}").toAbsolutePath().normalize();
    Path run = Files.createDirectories(dir.resolve("run"));
    Path out = Files.createFile(run.resolve("diagnostics.tsv"));
    var listener =
        new CompileFindings.Listener(
            Set.of(source), null, dir, out, false, ":compileJava", GeneratedPaths.DEFAULT);
    int threads = 8;
    int lines = 200;

    // In a parallel build, every module's compile prints to every listener at once.
    runConcurrently(
        threads,
        thread -> {
          for (int line = 1; line <= lines; line++) {
            listener.onOutput(source + ":" + line + ": warning: [removal] thread " + thread + "\n");
          }
        });

    List<FileFinding> written = FileFinding.read(out);
    assertThat(written).hasSize(threads * lines);
    for (int thread = 0; thread < threads; thread++) {
      String message = "thread " + thread;
      assertThat(written.stream().filter(f -> f.message().equals(message)).map(FileFinding::line))
          .containsExactlyElementsOf(IntStream.rangeClosed(1, lines).boxed().toList());
    }

    // The compile finishes, emptying run/ as merge does, while other compiles still print.
    CountDownLatch printing = new CountDownLatch(threads);
    runConcurrently(
        threads + 1,
        thread -> {
          if (thread == threads) {
            awaitUninterruptibly(printing);
            try {
              CompileFindings.deleteContents(run);
            } catch (IOException e) {
              throw new UncheckedIOException(e);
            }
            return;
          }
          printing.countDown();
          for (int line = 1; line <= lines; line++) {
            listener.onOutput(source + ":" + line + ": warning: [removal] late\n");
          }
        });

    assertThat(out).doesNotExist();
  }

  // Runs the body on each of these threads at once, and rethrows what any of them threw.
  private static void runConcurrently(int threads, IntConsumer body) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<?>> done = new ArrayList<>();
      for (int thread = 0; thread < threads; thread++) {
        int id = thread;
        done.add(
            pool.submit(() -> {
              start.await();
              body.accept(id);
              return null;
            }));
      }
      start.countDown();
      for (Future<?> future : done) {
        future.get(1, TimeUnit.MINUTES);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  private static void awaitUninterruptibly(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
