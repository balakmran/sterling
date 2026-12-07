package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Reading javac's lines, class files and the kept findings. */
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
  void aFindingSurvivesARowWithTabsAndNulls() {
    var finding =
        new FileFinding("javac", null, "error", "src/A.java", 3, "a\tb\\c\nd", ":compileJava");

    assertThat(FileFinding.fromRow(finding.toRow())).isEqualTo(finding);
    assertThat(finding.toRow()).doesNotContain("\n");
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
    assertThat(CompileFindings.current(state, dir)).containsExactly(KEPT, REPLACED);

    Path run = Files.createDirectories(state.resolve(CompileFindings.RUN));
    FileFinding.write(run.resolve(CompileFindings.DIAGNOSTICS), List.of(FAILED));
    Files.writeString(run.resolve(CompileFindings.ARGUMENTS), runArguments);
    return state;
  }

  @Test
  void aFailedCompilesFindingsReplaceOnlyTheirFilesFindings() throws IOException {
    Path state = failedCompile("same", "same");

    assertThat(CompileFindings.current(state, dir)).containsExactlyInAnyOrder(KEPT, FAILED);
  }

  @Test
  void aFailedCompileWithOtherArgumentsReplacesEveryFinding() throws IOException {
    Path state = failedCompile("lenient", "strict");

    assertThat(CompileFindings.current(state, dir)).containsExactly(FAILED);
  }

  @Test
  void aDeletedSourcesFindingsGoWhileACompileFails() throws IOException {
    Path state = failedCompile("same", "same");
    Files.delete(dir.resolve("A.java"));

    assertThat(CompileFindings.current(state, dir)).containsExactly(FAILED);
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
}
