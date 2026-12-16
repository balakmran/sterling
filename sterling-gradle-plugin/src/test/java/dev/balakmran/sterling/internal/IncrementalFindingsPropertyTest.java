package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;
import net.jqwik.api.state.Action;
import net.jqwik.api.state.ActionChain;
import net.jqwik.api.state.Transformer;
import org.jspecify.annotations.Nullable;

/**
 * The findings kept across incremental compiles: whatever edits, deletions and compiles came
 * before, a successful compile leaves the findings a full compile of the sources as they stand
 * would report, and a failed one shows its own in place of the same files'.
 *
 * <p>Each compile is simulated as Gradle runs one: it recompiles the changed sources and any others
 * it chooses, deletes the class files of deleted and recompiled sources, writes new ones, or
 * restores them all when the compile fails, and recompiles everything when the arguments change. A
 * source's findings depend on its content, and for a source with classes also on what it uses,
 * which can change without it.
 */
class IncrementalFindingsPropertyTest {
  private static final List<String> NAMES = List.of("A", "B", "C", "D", "E");
  private static @Nullable Path root;

  @BeforeContainer
  static void createRoot() throws IOException {
    root = Files.createTempDirectory("sterling-findings");
  }

  @AfterContainer
  static void deleteRoot() throws IOException {
    if (root != null) {
      delete(root);
    }
  }

  @Property(tries = 300)
  void keptFindingsAreWhatAFullCompileWouldReport(@ForAll("builds") ActionChain<Build> chain) {
    chain.run();
  }

  @Provide
  Arbitrary<ActionChain<Build>> builds() {
    return ActionChain.startWith(Build::new)
        .withAction(new Edit())
        .withAction(new Delete())
        .withAction(new Compile())
        .withMaxTransformations(30);
  }

  /** Adds or changes a source: its classes, of none, one or several, and its findings. */
  static final class Edit implements Action.Independent<Build> {
    @Override
    public Arbitrary<Transformer<Build>> transformer() {
      return Combinators.combine(
              Arbitraries.of(NAMES),
              Arbitraries.subsetOf("", "$1", "Extra"),
              Arbitraries.integers().between(0, 2))
          .as((name, classes, findings) ->
              Transformer.mutate(
                  "edit "
                      + name
                      + ": classes "
                      + classes.stream().map(name::concat).sorted().toList()
                      + ", "
                      + findings
                      + " findings",
                  build -> build.edit(name, new TreeSet<>(classes), findings)));
    }
  }

  /** Deletes a source. */
  static final class Delete implements Action.Dependent<Build> {
    @Override
    public boolean precondition(Build build) {
      return !build.sources.isEmpty();
    }

    @Override
    public Arbitrary<Transformer<Build>> transformer(Build build) {
      return Arbitraries.of(build.sources.keySet())
          .map(name -> Transformer.mutate("delete " + name, b -> b.delete(name)));
    }
  }

  /**
   * Compiles: the changed sources and some others, with the same arguments or new ones, and
   * successfully or not. What some recompiled sources use may have changed their findings.
   */
  static final class Compile implements Action.Independent<Build> {
    @Override
    public Arbitrary<Transformer<Build>> transformer() {
      return Combinators.combine(
              Arbitraries.subsetOf(NAMES),
              Arbitraries.of(false, false, false, true),
              Arbitraries.of(false, false, true),
              Arbitraries.subsetOf(NAMES),
              Arbitraries.integers().between(0, 2))
          .as((extra, newArguments, fails, changedUses, findings) ->
              Transformer.mutate(
                  "compile"
                      + (fails ? " failing" : "")
                      + (newArguments ? " with new arguments" : "")
                      + ", also "
                      + new TreeSet<>(extra)
                      + ", uses changed in "
                      + new TreeSet<>(changedUses),
                  build ->
                      build.compile(
                          new TreeSet<>(extra),
                          newArguments,
                          fails,
                          new TreeSet<>(changedUses),
                          findings)));
    }
  }

  /** A module's sources, class files and Sterling's state, beside what they should hold. */
  static final class Build {
    private final Path base;
    private final Path state;
    private final Path classes;

    /** Each source's class names and findings. */
    final Map<String, Source> sources = new TreeMap<>();

    /** The class files each source's last compile wrote, still in the destination directory. */
    private final Map<String, Set<String>> written = new TreeMap<>();

    /** Sources changed or added since the last successful compile. */
    private final Set<String> changed = new TreeSet<>();

    /** Sources deleted since then, whose class files are still there. */
    private final Set<String> deleted = new TreeSet<>();

    private @Nullable List<FileFinding> recorded;
    private int arguments;
    private String recordedArguments = "";
    private boolean failed;
    private int edits;
    private long clock;

    record Source(Set<String> classes, List<FileFinding> findings) {}

    Build() {
      try {
        base = Files.createTempDirectory(root, "module");
        state = Files.createDirectories(base.resolve("build/sterling/compile/compileJava"));
        classes = Files.createDirectories(base.resolve("build/classes/java/main"));
        Files.createDirectories(base.resolve("src/main/java/p"));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    void edit(String name, Set<String> classSuffixes, int findings) {
      edits++;
      write(base.resolve(path(name)), ("// edit " + edits).getBytes(StandardCharsets.UTF_8));
      Set<String> names = new TreeSet<>();
      classSuffixes.forEach(suffix -> names.add(name + suffix));
      sources.put(name, new Source(names, findings(name, findings, edits)));
      changed.add(name);
    }

    void delete(String name) {
      try {
        Files.delete(base.resolve(path(name)));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      sources.remove(name);
      changed.remove(name);
      deleted.add(name);
    }

    void compile(
        Set<String> extra,
        boolean newArguments,
        boolean fails,
        Set<String> changedUses,
        int findings) {
      if (newArguments) {
        arguments++;
      }
      String hash = "arguments " + arguments;
      boolean full = recorded == null || !hash.equals(recordedArguments);
      Set<String> compiled = new TreeSet<>(full ? sources.keySet() : changed);
      if (!full) {
        extra.stream().filter(sources::containsKey).forEach(compiled::add);
      }
      if (!full && !failed && compiled.isEmpty() && deleted.isEmpty()) {
        return; // Up to date: Gradle doesn't run the task.
      }
      if (failed && compiled.isEmpty()) {
        compiled.addAll(sources.keySet());
      }
      // What a source uses changes its findings only through its classes; until a compile
      // succeeds, Gradle recompiles it again.
      for (String name : compiled) {
        Source source = source(name);
        if (changedUses.contains(name) && !source.classes().isEmpty()) {
          sources.put(name, new Source(source.classes(), findings(name, findings, ++edits)));
          changed.add(name);
        }
      }

      CompileFindings.begin(state.resolve(CompileFindings.RUN), classes, hash, "settings", false);
      List<FileFinding> reported = new ArrayList<>();
      compiled.forEach(name -> reported.addAll(source(name).findings()));
      Path diagnostics = state.resolve(CompileFindings.RUN).resolve(CompileFindings.DIAGNOSTICS);

      if (fails && !compiled.isEmpty()) {
        reported.add(
            new FileFinding(
                "javac",
                null,
                "error",
                path(compiled.iterator().next()),
                1,
                "cannot find symbol",
                ":compileJava"));
        FileFinding.write(diagnostics, reported);
        // Gradle restores the class files of a failed compile.
        failed = true;
        assertThat(CompileFindings.current(state, base))
            .containsExactlyInAnyOrderElementsOf(whileFailed(reported, hash));
        return;
      }

      FileFinding.write(diagnostics, reported);
      Set<String> stale = new TreeSet<>(deleted);
      stale.addAll(full ? written.keySet() : compiled);
      stale.forEach(name -> deleteClasses(written.remove(name)));
      for (String name : compiled) {
        Set<String> files = new TreeSet<>();
        for (String className : source(name).classes()) {
          String file = "p/" + className + ".class";
          write(classes.resolve(file), classFile("p/" + className, name + ".java"));
          files.add(file);
        }
        written.put(name, files);
      }

      List<FileFinding> expected = new ArrayList<>();
      sources.values().forEach(source -> expected.addAll(source.findings()));
      Map<String, String> paths = new TreeMap<>();
      sources.keySet().forEach(name -> paths.put(path(name), "p/" + name + ".java"));

      assertThat(CompileFindings.merge(state, base, classes, paths, hash))
          .containsExactlyInAnyOrderElementsOf(expected);
      assertThat(CompileFindings.current(state, base))
          .containsExactlyInAnyOrderElementsOf(expected);
      recorded = expected;
      recordedArguments = hash;
      changed.clear();
      deleted.clear();
      failed = false;
    }

    // A failed compile's findings, and the last ones in other files that still exist, unless the
    // arguments changed.
    private List<FileFinding> whileFailed(List<FileFinding> reported, String hash) {
      if (recorded == null || !hash.equals(recordedArguments)) {
        return reported;
      }
      Set<String> files = new TreeSet<>();
      reported.forEach(finding -> files.add(finding.file()));
      List<FileFinding> current = new ArrayList<>(reported);
      for (FileFinding finding : recorded) {
        if (!files.contains(finding.file()) && Files.exists(base.resolve(finding.file()))) {
          current.add(finding);
        }
      }
      return current;
    }

    private void deleteClasses(@Nullable Set<String> files) {
      if (files != null) {
        for (String file : files) {
          try {
            Files.delete(classes.resolve(file));
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
        }
      }
    }

    // Each write is a second later than the last, as a new compile's would be.
    private void write(Path file, byte[] bytes) {
      try {
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000_000_000L + 1000 * ++clock));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    private Source source(String name) {
      return Objects.requireNonNull(sources.get(name), name);
    }

    private static String path(String name) {
      return "src/main/java/p/" + name + ".java";
    }

    private static List<FileFinding> findings(String name, int count, int edit) {
      List<FileFinding> findings = new ArrayList<>();
      for (int i = 0; i < count; i++) {
        findings.add(
            new FileFinding(
                "ErrorProne",
                "Rule" + i,
                "warning",
                path(name),
                i + 1,
                "after edit " + edit,
                ":compileJava"));
      }
      return findings;
    }

    @Override
    public String toString() {
      return "sources " + sources.keySet() + ", changed " + changed + ", deleted " + deleted;
    }
  }

  /** The smallest class file javac could write: a class and its SourceFile attribute. */
  static byte[] classFile(String className, String sourceFile) {
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      out.writeInt(0xCAFEBABE);
      out.writeShort(0);
      out.writeShort(65);
      out.writeShort(7);
      out.writeByte(1);
      out.writeUTF(className);
      out.writeByte(7);
      out.writeShort(1);
      out.writeByte(1);
      out.writeUTF("java/lang/Object");
      out.writeByte(7);
      out.writeShort(3);
      out.writeByte(1);
      out.writeUTF("SourceFile");
      out.writeByte(1);
      out.writeUTF(sourceFile);
      out.writeShort(0x0020);
      out.writeShort(2);
      out.writeShort(4);
      out.writeShort(0);
      out.writeShort(0);
      out.writeShort(0);
      out.writeShort(1);
      out.writeShort(5);
      out.writeInt(2);
      out.writeShort(6);
      out.flush();
      return bytes.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void delete(Path directory) throws IOException {
    try (Stream<Path> files = Files.walk(directory)) {
      for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(file);
      }
    }
  }
}
