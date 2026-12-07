package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.file.Directory;
import org.gradle.api.logging.StandardOutputListener;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.jspecify.annotations.Nullable;

/**
 * Keeps the diagnostics javac prints for one compilation, merged across incremental compiles.
 *
 * <p>Gradle offers no in-build way to read what a compilation reported, so a listener on the task's
 * logging reads the lines javac prints, whether it runs in the Gradle process or in a compiler
 * daemon. In a parallel build the listener hears every module's lines, so it keeps those in the
 * task's own sources.
 *
 * <p>The state lives in the task's directory under {@code build/sterling/compile/}, an output of
 * the compile task, so an up-to-date compile keeps it and the build cache restores it:
 *
 * <ul>
 *   <li>{@code findings.tsv}: the findings after the last successful compile;
 *   <li>{@code classes.tsv}: each class file and the source it came from;
 *   <li>{@code classless.tsv}: the hash of each source that compiles to no class, such as a {@code
 *       package-info.java} without annotations;
 *   <li>{@code arguments.txt}: the hash of the compiler arguments;
 *   <li>{@code run/}: the running or failed compile's diagnostics and its class files' stamps
 *       before it ran. A successful compile empties it.
 * </ul>
 *
 * <p>An incremental compile reports only the sources it recompiles. A source's findings are
 * replaced when the compile reported one in it, when a class file it compiles to was written or
 * deleted, or when it has no class and its content changed. A compile whose arguments changed is a
 * full one, as it is for Gradle, and replaces them all. Nothing is recorded while {@code stlFix}
 * patches: its compile adds {@code -nowarn}.
 */
public final class CompileFindings {
  static final String FINDINGS = "findings.tsv";
  static final String CLASSES = "classes.tsv";
  static final String CLASSLESS = "classless.tsv";
  static final String RUN = "run";
  static final String DIAGNOSTICS = "diagnostics.tsv";
  static final String BEFORE = "before.tsv";
  static final String ARGUMENTS = "arguments.txt";

  // Sources under build/generate*, which Error Prone skips too; either separator.
  private static final String GENERATED = ".*[/\\\\]build[/\\\\]generate[^/\\\\]*[/\\\\].*";

  private CompileFindings() {}

  /** Starts listening before the compilation runs; a {@code doFirst} action. */
  public static final class Start implements Action<Task> {
    private final File projectDir;
    private final Provider<Directory> stateDir;
    private final Provider<Boolean> warningsAsErrors;

    /**
     * Creates the action.
     *
     * @param projectDir the project's directory, which findings' paths are relative to
     * @param stateDir the compile task's directory under {@code build/sterling/compile/}
     * @param warningsAsErrors the {@code errorProne.warningsAsErrors} setting
     */
    public Start(
        File projectDir, Provider<Directory> stateDir, Provider<Boolean> warningsAsErrors) {
      this.projectDir = projectDir;
      this.stateDir = stateDir;
      this.warningsAsErrors = warningsAsErrors;
    }

    @Override
    public void execute(Task task) {
      JavaCompile compile = (JavaCompile) task;
      if (patching(compile)) {
        return;
      }
      Path run = stateDir.get().getAsFile().toPath().resolve(RUN);
      try {
        deleteContents(run);
        Files.createDirectories(run);
        Files.writeString(run.resolve(DIAGNOSTICS), "", StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      ClassFiles.writeMap(
          run.resolve(BEFORE),
          ClassFiles.stamps(compile.getDestinationDirectory().get().getAsFile().toPath()));
      Set<Path> sources =
          compile.getSource().getFiles().stream()
              .map(file -> file.toPath().toAbsolutePath().normalize())
              .collect(Collectors.toSet());
      task.getLogging()
          .addStandardErrorListener(
              new Listener(
                  sources,
                  projectDir.toPath(),
                  run.resolve(DIAGNOSTICS),
                  warningsAsErrors.get(),
                  task.getPath()));
    }
  }

  /** Merges what the compilation reported once it succeeded; a {@code doLast} action. */
  public static final class Finish implements Action<Task> {
    private final File projectDir;
    private final Provider<Directory> stateDir;

    /**
     * Creates the action.
     *
     * @param projectDir the project's directory, which findings' paths are relative to
     * @param stateDir the compile task's directory under {@code build/sterling/compile/}
     */
    public Finish(File projectDir, Provider<Directory> stateDir) {
      this.projectDir = projectDir;
      this.stateDir = stateDir;
    }

    @Override
    public void execute(Task task) {
      JavaCompile compile = (JavaCompile) task;
      if (patching(compile)) {
        return;
      }
      Path base = projectDir.toPath().toAbsolutePath().normalize();
      // Each source's path in the project, and in its source directory: its package path.
      Map<String, String> sources = new TreeMap<>();
      compile
          .getSource()
          .visit(details -> {
            if (!details.isDirectory()) {
              sources.put(
                  SourcePaths.relative(base, details.getFile()),
                  details.getRelativePath().getPathString());
            }
          });
      merge(
          stateDir.get().getAsFile().toPath(),
          base,
          compile.getDestinationDirectory().get().getAsFile().toPath(),
          sources,
          arguments(compile, base));
    }
  }

  /**
   * Merges a successful compile's diagnostics into the last findings, and empties {@code run/}.
   *
   * @param state the compile task's directory under {@code build/sterling/compile/}
   * @param base the project directory
   * @param classes the compilation's destination directory
   * @param sources the compilation's sources, relative to the project directory, each with its path
   *     relative to its source directory
   * @param arguments the hash of the compiler arguments
   */
  static void merge(
      Path state, Path base, Path classes, Map<String, String> sources, String arguments) {
    Path run = state.resolve(RUN);
    List<FileFinding> reported = FileFinding.read(run.resolve(DIAGNOSTICS));
    Map<String, String> before = ClassFiles.readMap(run.resolve(BEFORE));
    Map<String, String> after = ClassFiles.stamps(classes);
    // Gradle recompiles everything when the arguments change, but keeps this state.
    boolean full =
        !Files.isRegularFile(state.resolve(FINDINGS))
            || !arguments.equals(readString(state.resolve(ARGUMENTS)));
    Map<String, String> oldClasses = ClassFiles.readMap(state.resolve(CLASSES));
    Map<String, String> oldClassless = ClassFiles.readMap(state.resolve(CLASSLESS));

    Map<String, List<String>> byPackagePath = new HashMap<>();
    Map<String, List<String>> byName = new HashMap<>();
    sources.forEach((source, packagePath) -> {
      byPackagePath.computeIfAbsent(packagePath, n -> new ArrayList<>()).add(source);
      String name = source.substring(source.lastIndexOf('/') + 1);
      byName.computeIfAbsent(name, n -> new ArrayList<>()).add(source);
    });

    Set<String> replaced = new HashSet<>();
    Map<String, String> newClasses = new TreeMap<>();
    for (var entry : after.entrySet()) {
      String classFile = entry.getKey();
      String oldSource = oldClasses.get(classFile);
      if (entry.getValue().equals(before.get(classFile)) && oldSource != null) {
        newClasses.put(classFile, oldSource);
        continue;
      }
      ClassFiles.sourcePath(classes.resolve(classFile))
          .map(packagePath -> sourceOf(packagePath, byPackagePath, byName))
          .ifPresent(found -> {
            replaced.addAll(found);
            if (found.size() == 1) {
              newClasses.put(classFile, found.get(0));
            }
          });
    }
    for (var entry : oldClasses.entrySet()) {
      if (!after.containsKey(entry.getKey())) {
        replaced.add(entry.getValue());
      }
    }

    Set<String> withClasses = new HashSet<>(newClasses.values());
    Map<String, String> newClassless = new TreeMap<>();
    for (String source : sources.keySet()) {
      if (!withClasses.contains(source)) {
        String hash = ClassFiles.hash(base.resolve(source));
        newClassless.put(source, hash);
        if (!hash.equals(oldClassless.get(source))) {
          replaced.add(source);
        }
      }
    }
    reported.forEach(finding -> replaced.add(finding.file()));

    List<FileFinding> merged = new ArrayList<>(reported);
    if (!full) {
      for (FileFinding finding : FileFinding.read(state.resolve(FINDINGS))) {
        if (sources.containsKey(finding.file()) && !replaced.contains(finding.file())) {
          merged.add(finding);
        }
      }
    }
    FileFinding.write(state.resolve(FINDINGS), merged);
    ClassFiles.writeMap(state.resolve(CLASSES), newClasses);
    ClassFiles.writeMap(state.resolve(CLASSLESS), newClassless);
    try {
      Files.writeString(state.resolve(ARGUMENTS), arguments, StandardCharsets.UTF_8);
      deleteContents(run);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * A compile's findings as they stand: the last successful compile's, with a failed or unfinished
   * compile's in place of the same files' findings.
   *
   * @param state the compile task's directory under {@code build/sterling/compile/}
   * @return the findings
   */
  static List<FileFinding> current(Path state) {
    List<FileFinding> last = FileFinding.read(state.resolve(FINDINGS));
    Path diagnostics = state.resolve(RUN).resolve(DIAGNOSTICS);
    if (!Files.isRegularFile(diagnostics)) {
      return last;
    }
    List<FileFinding> failed = FileFinding.read(diagnostics);
    Set<String> files = failed.stream().map(FileFinding::file).collect(Collectors.toSet());
    List<FileFinding> current = new ArrayList<>(failed);
    last.stream().filter(finding -> !files.contains(finding.file())).forEach(current::add);
    return current;
  }

  // A source is found by its package path; a file in a directory that doesn't match its package
  // is found by name alone.
  private static List<String> sourceOf(
      String packagePath,
      Map<String, List<String>> byPackagePath,
      Map<String, List<String>> byName) {
    List<String> matching = byPackagePath.getOrDefault(packagePath, List.of());
    if (!matching.isEmpty()) {
      return matching;
    }
    return byName.getOrDefault(packagePath.substring(packagePath.lastIndexOf('/') + 1), List.of());
  }

  // Relative to the project, so the hash is the same in another checkout.
  private static String arguments(JavaCompile compile, Path base) {
    String all = String.join("\n", compile.getOptions().getAllCompilerArgs());
    return ClassFiles.hash(all.replace(base.toString(), "").getBytes(StandardCharsets.UTF_8));
  }

  private static String readString(Path file) {
    try {
      return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // stlFix's compile adds -nowarn and patches sources: what it prints isn't what the gate finds.
  private static boolean patching(JavaCompile compile) {
    return compile.getOptions().getCompilerArgumentProviders().stream()
        .anyMatch(provider -> provider instanceof NoWarn);
  }

  private static void deleteContents(Path directory) throws IOException {
    if (!Files.isDirectory(directory)) {
      return;
    }
    try (Stream<Path> files = Files.walk(directory)) {
      for (Path file : files.sorted((a, b) -> b.compareTo(a)).toList()) {
        if (!file.equals(directory)) {
          Files.delete(file);
        }
      }
    }
  }

  /** Writes the task's own diagnostics as javac prints them. */
  static final class Listener implements StandardOutputListener {
    private final Set<Path> sources;
    private final Path base;
    private final Path out;
    private final boolean warningsAsErrors;
    private final String taskPath;
    private @Nullable Map<Path, Path> realSources;

    Listener(Set<Path> sources, Path base, Path out, boolean warningsAsErrors, String taskPath) {
      this.sources = sources;
      this.base = base;
      this.out = out;
      this.warningsAsErrors = warningsAsErrors;
      this.taskPath = taskPath;
    }

    @Override
    public synchronized void onOutput(CharSequence output) {
      StringBuilder rows = new StringBuilder();
      for (String line : (Iterable<String>) output.toString().lines()::iterator) {
        JavacDiagnostic.parse(line)
            .flatMap(this::finding)
            .ifPresent(finding -> rows.append(finding.toRow()).append('\n'));
      }
      if (rows.length() > 0) {
        try {
          // Never creates it: once the compile finished, its lines go nowhere.
          Files.writeString(out, rows, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        } catch (NoSuchFileException e) {
          // The compile finished, and another task printed a line about the same source.
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      }
    }

    private Optional<FileFinding> finding(JavacDiagnostic diagnostic) {
      Path printed;
      try {
        printed = Path.of(diagnostic.path()).toAbsolutePath().normalize();
      } catch (RuntimeException e) {
        return Optional.empty();
      }
      Path source = sources.contains(printed) ? printed : realSources().get(real(printed));
      boolean error = diagnostic.error() || warningsAsErrors;
      // Generated code's warnings are the generator's; an error still fails the compile.
      if (source == null || (!error && source.toString().matches(GENERATED))) {
        return Optional.empty();
      }
      return Optional.of(
          new FileFinding(
              diagnostic.tool(),
              diagnostic.key(),
              error ? "error" : "warning",
              SourcePaths.relative(base, source.toFile()),
              diagnostic.line(),
              diagnostic.message(),
              taskPath));
    }

    // Only when a printed path isn't one of the sources as given, as through a symbolic link.
    private Map<Path, Path> realSources() {
      if (realSources == null) {
        Map<Path, Path> real = new HashMap<>();
        sources.forEach(source -> real.put(real(source), source));
        realSources = real;
      }
      return realSources;
    }

    private static Path real(Path path) {
      try {
        return path.toRealPath();
      } catch (IOException e) {
        return path;
      }
    }
  }
}
