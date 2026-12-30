package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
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
 * task's own sources and in what its annotation processors generate. A line carries no task, so two
 * compilations that share a source file, which no build should, each keep the other's lines about
 * it.
 *
 * <p>The state lives in the task's directory under {@code build/sterling/compile/}, an output of
 * the compile task, so an up-to-date compile keeps it and the build cache restores it:
 *
 * <ul>
 *   <li>{@code findings.tsv}: the findings after the last successful compile;
 *   <li>{@code classes.tsv}: each class file and the source it came from;
 *   <li>{@code classless.tsv}: the hash of each source that compiles to no class, such as a {@code
 *       package-info.java} without annotations;
 *   <li>{@code sources.tsv}: each source and its path in its source directory, which finds it again
 *       after a move that Gradle doesn't recompile it for;
 *   <li>{@code arguments.txt}: the hash of the compiler arguments and {@code warningsAsErrors};
 *   <li>{@code settings.txt}: the severity settings the findings were made under, which {@code
 *       stlFindings} compares with the current ones to mark them stale;
 *   <li>{@code run/}: the running or failed compile's diagnostics, the hash of its arguments, its
 *       settings and its class files' stamps before it ran. A successful compile empties it.
 * </ul>
 *
 * <p>An incremental compile reports only the sources it recompiles. A source's findings are
 * replaced when the compile reported one in it, when a class file it compiles to was written or
 * deleted, or when it has no class and its content changed. A compile whose arguments changed is a
 * full one, as it is for Gradle, and replaces them all; so does a failed one, since Error Prone
 * stops only after flow analysis of every source. Nothing is recorded while {@code stlFix} patches:
 * its compile adds {@code -nowarn}.
 */
public final class CompileFindings {
  static final String FINDINGS = "findings.tsv";
  static final String CLASSES = "classes.tsv";
  static final String CLASSLESS = "classless.tsv";
  static final String SOURCES = "sources.tsv";

  /** The directory of a running or failed compile's state. */
  public static final String RUN = "run";

  static final String DIAGNOSTICS = "diagnostics.tsv";
  static final String BEFORE = "before.tsv";
  static final String ARGUMENTS = "arguments.txt";
  static final String SETTINGS = "settings.txt";

  /** In {@code run/}, marks a compile that ran without the {@code -Werror} its project gave it. */
  static final String OWN_WERROR = "own-werror";

  private static final String NEW_CODE_ONLY = "newCodeOnly=true";
  private static final String OWN_WERROR_SETTING = "ownWerror=true";

  private CompileFindings() {}

  /** Starts listening before the compilation runs; a {@code doFirst} action. */
  public static final class Start implements Action<Task> {
    private final File projectDir;
    private final File rootDir;
    private final Provider<Directory> stateDir;
    private final Provider<Boolean> warningsAsErrors;
    private final Provider<String> settings;
    private final Provider<String> generated;

    /**
     * Creates the action.
     *
     * @param projectDir the project's directory, which findings' paths are relative to
     * @param rootDir the root project's directory
     * @param stateDir the compile task's directory under {@code build/sterling/compile/}
     * @param warningsAsErrors the {@code errorProne.warningsAsErrors} setting
     * @param settings the severity settings, as {@link #settings(boolean, boolean, boolean)} writes
     *     them
     * @param generated the project's rule for generated sources, from {@link GeneratedPaths}
     */
    public Start(
        File projectDir,
        File rootDir,
        Provider<Directory> stateDir,
        Provider<Boolean> warningsAsErrors,
        Provider<String> settings,
        Provider<String> generated) {
      this.projectDir = projectDir;
      this.rootDir = rootDir;
      this.stateDir = stateDir;
      this.warningsAsErrors = warningsAsErrors;
      this.settings = settings;
      this.generated = generated;
    }

    @Override
    public void execute(Task task) {
      JavaCompile compile = (JavaCompile) task;
      // The project's own -Werror would stop Error Prone at javac's first warning, before it
      // reports or, in stlFix's compile, patches: Finish enforces it instead.
      boolean ownWerror = OwnWerror.remove(compile.getOptions());
      if (patching(compile)) {
        return;
      }
      Path run = stateDir.get().getAsFile().toPath().resolve(RUN);
      // Recorded as javac prints them when stlLintNewCode judges: it has to tell errors apart.
      String recorded = settings.get();
      boolean errors = !newCodeOnly(recorded) && (warningsAsErrors.get() || ownWerror);
      begin(
          run,
          compile.getDestinationDirectory().get().getAsFile().toPath(),
          arguments(
              compile, projectDir.toPath(), rootDir.toPath(), warningsAsErrors.get() || ownWerror),
          recorded,
          ownWerror);
      Set<Path> sources =
          compile.getSource().getFiles().stream()
              .map(file -> file.toPath().toAbsolutePath().normalize())
              .collect(Collectors.toSet());
      File processorOutput =
          compile.getOptions().getGeneratedSourceOutputDirectory().getAsFile().getOrNull();
      task.getLogging()
          .addStandardErrorListener(
              new Listener(
                  sources,
                  processorOutput == null
                      ? null
                      : processorOutput.toPath().toAbsolutePath().normalize(),
                  projectDir.toPath(),
                  run.resolve(DIAGNOSTICS),
                  errors,
                  task.getPath(),
                  generated.get()));
    }
  }

  /**
   * Merges what the compilation reported once it succeeded, then fails it on a warning while
   * warnings are errors; a {@code doLast} action.
   *
   * <p>javac gets no {@code -Werror} for these compilations ({@link WarningsAsErrors}), so Error
   * Prone and NullAway report every finding before the warnings fail the task. It fails on every
   * finding the compilation's state holds, not only those this run printed, so it doesn't depend on
   * the next run compiling everything again. A warning in the compilation's sources or in what its
   * annotation processors generate fails it; one javac prints without a source file, such as an
   * {@code [options]} one, isn't captured and doesn't.
   *
   * <p>A {@code -Werror} the project gives the compilation itself is handled the same way: {@link
   * Start} takes it out of javac's arguments for the run, and this action fails on the warnings
   * ({@link OwnWerror}).
   *
   * <p>With {@code errorProne.newCodeFrom} set it fails on none: {@code stlLintNewCode} does, on
   * those on new code.
   */
  public static final class Finish implements Action<Task> {
    private final File projectDir;
    private final File rootDir;
    private final Provider<Directory> stateDir;
    private final Provider<Boolean> warningsAsErrors;
    private final Provider<RegularFile> findingsFile;

    /**
     * Creates the action.
     *
     * @param projectDir the project's directory, which findings' paths are relative to
     * @param rootDir the root project's directory
     * @param stateDir the compile task's directory under {@code build/sterling/compile/}
     * @param warningsAsErrors the {@code errorProne.warningsAsErrors} setting
     * @param findingsFile the module's findings file, which a failure names
     */
    public Finish(
        File projectDir,
        File rootDir,
        Provider<Directory> stateDir,
        Provider<Boolean> warningsAsErrors,
        Provider<RegularFile> findingsFile) {
      this.projectDir = projectDir;
      this.rootDir = rootDir;
      this.stateDir = stateDir;
      this.warningsAsErrors = warningsAsErrors;
      this.findingsFile = findingsFile;
    }

    @Override
    public void execute(Task task) {
      JavaCompile compile = (JavaCompile) task;
      if (patching(compile)) {
        OwnWerror.restore(compile.getOptions());
        return;
      }
      Path base = projectDir.toPath().toAbsolutePath().normalize();
      Path state = stateDir.get().getAsFile().toPath();
      boolean ownWerror = Files.exists(state.resolve(RUN).resolve(OWN_WERROR));
      boolean errors =
          !newCodeOnly(readString(state.resolve(RUN).resolve(SETTINGS)))
              && (warningsAsErrors.get() || ownWerror);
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
      List<FileFinding> findings =
          merge(
              state,
              base,
              compile.getDestinationDirectory().get().getAsFile().toPath(),
              sources,
              arguments(compile, base, rootDir.toPath(), warningsAsErrors.get() || ownWerror));
      // After merge, which hashes the arguments the compile ran with; for what reads them later.
      OwnWerror.restore(compile.getOptions());
      // javac only warned: an error would have failed it before this action. Counted as the
      // findings file lists them, since javac prints some twice.
      long warnings = findings.stream().distinct().count();
      if (warnings > 0 && errors) {
        throw new GradleException(
            warningsFailMessage(
                warnings,
                warningsAsErrors.get(),
                SourcePaths.relative(rootDir.toPath(), findingsFile.get().getAsFile())));
      }
    }
  }

  /**
   * Readies {@code run/} for a compile: no diagnostics yet, the hash of its arguments, its settings
   * and its class files' stamps before it runs.
   *
   * @param run the compile task's {@code run/} directory
   * @param classes the compilation's destination directory
   * @param arguments the hash of the compiler arguments
   * @param settings the severity settings, as {@link #settings(boolean, boolean, boolean)} writes
   *     them
   * @param ownWerror whether the compilation's own arguments had {@code -Werror}
   */
  static void begin(Path run, Path classes, String arguments, String settings, boolean ownWerror) {
    try {
      deleteContents(run);
      Files.createDirectories(run);
      Files.writeString(run.resolve(DIAGNOSTICS), "", StandardCharsets.UTF_8);
      Files.writeString(run.resolve(ARGUMENTS), arguments, StandardCharsets.UTF_8);
      // Kept with the findings, also through the build cache: stlLintNewCode needs it, and by
      // then the marker below is gone.
      Files.writeString(
          run.resolve(SETTINGS),
          ownWerror && newCodeOnly(settings) ? settings + "," + OWN_WERROR_SETTING : settings,
          StandardCharsets.UTF_8);
      if (ownWerror) {
        Files.writeString(run.resolve(OWN_WERROR), "", StandardCharsets.UTF_8);
      }
    } catch (IOException e) {
      throw FileErrors.of("Couldn't write to " + run, e);
    }
    ClassFiles.writeMap(run.resolve(BEFORE), ClassFiles.stamps(classes));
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
   * @return the findings now recorded, as {@code findings.tsv} holds them
   */
  static List<FileFinding> merge(
      Path state, Path base, Path classes, Map<String, String> sources, String arguments) {
    Path run = state.resolve(RUN);
    List<FileFinding> reported = FileFinding.read(run.resolve(DIAGNOSTICS));
    Map<String, String> before = ClassFiles.readMap(run.resolve(BEFORE));
    Map<String, String> after = ClassFiles.stamps(classes);
    // Gradle recompiles everything when the arguments change, but keeps this state.
    boolean full =
        !Files.isRegularFile(state.resolve(FINDINGS))
            || !arguments.equals(readString(state.resolve(ARGUMENTS)));
    Map<String, List<String>> byPackagePath = new HashMap<>();
    Map<String, List<String>> byName = new HashMap<>();
    sources.forEach((source, packagePath) -> {
      byPackagePath.computeIfAbsent(packagePath, n -> new ArrayList<>()).add(source);
      String name = source.substring(source.lastIndexOf('/') + 1);
      byName.computeIfAbsent(name, n -> new ArrayList<>()).add(source);
    });

    Map<String, String> moved =
        moved(state, packagePath -> byPackagePath.getOrDefault(packagePath, List.of()));
    Map<String, String> oldClasses = ClassFiles.readMap(state.resolve(CLASSES));
    oldClasses.replaceAll((classFile, source) -> moved.getOrDefault(source, source));
    Map<String, String> oldClassless = new HashMap<>();
    ClassFiles.readMap(state.resolve(CLASSLESS))
        .forEach((source, hash) -> oldClassless.put(moved.getOrDefault(source, source), hash));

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
      for (FileFinding finding : last(state, moved)) {
        if (sources.containsKey(finding.file()) && !replaced.contains(finding.file())) {
          merged.add(finding);
        }
      }
    }
    FileFinding.write(state.resolve(FINDINGS), merged);
    ClassFiles.writeMap(state.resolve(CLASSES), newClasses);
    ClassFiles.writeMap(state.resolve(CLASSLESS), newClassless);
    ClassFiles.writeMap(state.resolve(SOURCES), sources);
    try {
      Files.writeString(state.resolve(ARGUMENTS), arguments, StandardCharsets.UTF_8);
      Files.writeString(
          state.resolve(SETTINGS), readString(run.resolve(SETTINGS)), StandardCharsets.UTF_8);
      deleteContents(run);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't update " + state, e);
    }
    return merged;
  }

  /**
   * A compile's findings as they stand: the last successful compile's, with a failed or unfinished
   * compile's in place of the same files' findings.
   *
   * <p>A failed compile whose arguments changed, as when the profile did, was a full one: its
   * findings replace all of the last ones, whose severities may no longer hold. Last findings in a
   * file that no longer exists are dropped.
   *
   * @param state the compile task's directory under {@code build/sterling/compile/}
   * @param base the project directory, which findings' paths are relative to
   * @param directories the compile's source directories, where a source that moved is looked for
   * @return the findings
   */
  static List<FileFinding> current(Path state, Path base, List<File> directories) {
    List<FileFinding> last = last(state, moved(state, base, directories));
    Path run = state.resolve(RUN);
    Path diagnostics = run.resolve(DIAGNOSTICS);
    if (!Files.isRegularFile(diagnostics)) {
      return last;
    }
    List<FileFinding> current = new ArrayList<>(FileFinding.read(diagnostics));
    if (!readString(run.resolve(ARGUMENTS)).equals(readString(state.resolve(ARGUMENTS)))) {
      return current;
    }
    Set<String> files = current.stream().map(FileFinding::file).collect(Collectors.toSet());
    last.stream()
        .filter(finding -> !files.contains(finding.file()))
        .filter(finding -> Files.exists(base.resolve(finding.file())))
        .forEach(current::add);
    return current;
  }

  /**
   * The sources that moved to another source directory since they were last compiled.
   *
   * <p>Gradle knows a source by its path in its source directory. After such a move the compile is
   * up to date, and one from the build cache may have run in another checkout, where a source
   * outside the project has another path.
   *
   * @param state the compile task's directory under {@code build/sterling/compile/}
   * @param base the project directory, which the paths are relative to
   * @param directories the compile's source directories
   * @return each one's path now, by the recorded one
   */
  static Map<String, String> moved(Path state, Path base, List<File> directories) {
    return moved(
        state,
        packagePath ->
            directories.stream()
                .map(directory -> new File(directory, packagePath))
                .filter(File::isFile)
                .map(source -> SourcePaths.relative(base, source))
                .toList());
  }

  private static Map<String, String> moved(Path state, Function<String, List<String>> find) {
    Map<String, String> moved = new TreeMap<>();
    ClassFiles.readMap(state.resolve(SOURCES))
        .forEach((source, packagePath) -> {
          List<String> found = find.apply(packagePath);
          // With several, such as package-info.java, which one it became isn't known.
          if (found.size() == 1 && !found.get(0).equals(source)) {
            moved.put(source, found.get(0));
          }
        });
    return moved;
  }

  // The last successful compile's findings, at the paths their sources have now.
  private static List<FileFinding> last(Path state, Map<String, String> moved) {
    return FileFinding.read(state.resolve(FINDINGS)).stream()
        .map(finding -> {
          String file = finding.file();
          return file == null ? finding : finding.in(moved.getOrDefault(file, file));
        })
        .toList();
  }

  /**
   * The severity settings that {@link #current}'s findings were made under.
   *
   * <p>A failed or unfinished compile's when it left diagnostics, else the last successful one's.
   * Both share one value whenever {@link #current} mixes them: their arguments' hash includes the
   * settings, and a compile whose arguments changed replaces all the findings.
   *
   * @param state the compile task's directory under {@code build/sterling/compile/}
   * @return the settings, or an empty string when no compile recorded them
   */
  static String recordedSettings(Path state) {
    Path run = state.resolve(RUN);
    return Files.isRegularFile(run.resolve(DIAGNOSTICS))
        ? readString(run.resolve(SETTINGS))
        : readString(state.resolve(SETTINGS));
  }

  /**
   * Whether a compilation's own arguments have {@code -Werror}, in {@code compilerArgs} or from an
   * argument provider, also after a compile in this build failed while it had taken it out for its
   * run ({@link OwnWerror#given}).
   *
   * @param compile the compilation
   * @param state its directory under {@code build/sterling/compile/}
   * @return true when the project passes {@code -Werror} to it
   */
  public static boolean passesWerror(JavaCompile compile, File state) {
    return OwnWerror.given(compile.getOptions())
        || new File(new File(state, RUN), OWN_WERROR).isFile();
  }

  /**
   * The severity settings a compile's findings depend on, as one string.
   *
   * @param errorsAsWarnings the {@code errorsAsWarnings} setting
   * @param warningsAsErrors the {@code warningsAsErrors} setting
   * @param newCodeOnly whether {@code stlLintNewCode} judges the findings, as {@link
   *     WarningsAsErrors#isNewCodeOnly} says
   * @return the settings; the same as before 0.14.0 while {@code newCodeOnly} is false
   */
  public static String settings(
      boolean errorsAsWarnings, boolean warningsAsErrors, boolean newCodeOnly) {
    return "errorsAsWarnings="
        + errorsAsWarnings
        + ",warningsAsErrors="
        + warningsAsErrors
        + (newCodeOnly ? "," + NEW_CODE_ONLY : "");
  }

  /**
   * Whether {@code stlLintNewCode} judges the findings made under these settings.
   *
   * @param settings what {@link #settings} or {@link #recordedSettings} returned
   * @return true when the compile demoted its errors and failed on no finding
   */
  static boolean newCodeOnly(String settings) {
    return settings.contains(NEW_CODE_ONLY);
  }

  /**
   * Whether the project gave the compile {@code -Werror} itself, recorded only while {@link
   * #newCodeOnly} holds.
   *
   * @param settings what {@link #recordedSettings} returned
   * @return true when warnings are errors in that compile
   */
  static boolean ownWerror(String settings) {
    return settings.contains(OWN_WERROR_SETTING);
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

  // warningsAsErrors is no javac argument for these compiles, but changes every severity.
  private static String arguments(
      JavaCompile compile, Path base, Path root, boolean warningsAsErrors) {
    List<String> arguments = new ArrayList<>(compile.getOptions().getAllCompilerArgs());
    arguments.add("warningsAsErrors=" + warningsAsErrors);
    return arguments(arguments, base, root);
  }

  /**
   * The hash of a compile's arguments, the same in another checkout: without the project's and the
   * root project's directories, and with {@code /} separators.
   *
   * @param arguments the compiler arguments
   * @param base the project directory
   * @param root the root project's directory
   * @return the hash
   */
  static String arguments(List<String> arguments, Path base, Path root) {
    String all = String.join("\n", arguments).replace('\\', '/');
    // The project's first: it's usually inside the root's.
    for (Path directory : List.of(base, root)) {
      String prefix = directory.toAbsolutePath().normalize().toString().replace('\\', '/');
      all = all.replace(prefix, "");
    }
    return ClassFiles.hash(all.getBytes(StandardCharsets.UTF_8));
  }

  private static String readString(Path file) {
    try {
      return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read " + file, e);
    }
  }

  // stlFix's compile adds -nowarn and patches sources: what it prints isn't what the gate finds.
  private static boolean patching(JavaCompile compile) {
    return compile.getOptions().getCompilerArgumentProviders().stream()
        .anyMatch(provider -> provider instanceof NoWarn);
  }

  /**
   * Held while a listener appends to {@code run/} and while {@code run/} is emptied, so a delete
   * never meets a file a listener has open: Windows refuses that.
   */
  private static final Object RUN_FILES = new Object();

  /**
   * Deletes what a directory holds, but not the directory, waiting for any listener's write.
   *
   * @param directory the directory, which may not exist
   * @throws IOException if a file can't be deleted
   */
  static void deleteContents(Path directory) throws IOException {
    synchronized (RUN_FILES) {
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
  }

  /** Writes the task's own diagnostics as javac prints them. */
  static final class Listener implements StandardOutputListener {
    private final Set<Path> sources;
    private final @Nullable Path processorOutput;
    private final Path base;
    private final Path out;
    private final boolean warningsAsErrors;
    private final String taskPath;
    private final String generated;
    private @Nullable Map<Path, Path> realSources;
    private @Nullable Path realProcessorOutput;

    Listener(
        Set<Path> sources,
        @Nullable Path processorOutput,
        Path base,
        Path out,
        boolean warningsAsErrors,
        String taskPath,
        String generated) {
      this.sources = sources;
      this.processorOutput = processorOutput;
      this.base = base;
      this.out = out;
      this.warningsAsErrors = warningsAsErrors;
      this.taskPath = taskPath;
      this.generated = generated;
    }

    // Synchronized for the lazily filled fields; RUN_FILES is only ever taken inside it.
    @Override
    public synchronized void onOutput(CharSequence output) {
      StringBuilder rows = new StringBuilder();
      for (String line : (Iterable<String>) output.toString().lines()::iterator) {
        JavacDiagnostic.parse(line)
            .flatMap(this::finding)
            .ifPresent(finding -> rows.append(finding.toRow()).append('\n'));
      }
      if (rows.length() > 0) {
        // One lock for every listener: rows stay whole, and none is written while run/ empties.
        synchronized (RUN_FILES) {
          try {
            // Never creates it: once the compile finished, its lines go nowhere.
            Files.writeString(out, rows, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
          } catch (NoSuchFileException e) {
            // The compile finished, and another task printed a line about the same source.
          } catch (IOException e) {
            throw FileErrors.of("Couldn't write " + out, e);
          }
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
      boolean given = sources.contains(printed);
      Path real = given ? printed : real(printed);
      Path source = given ? printed : realSources().get(real);
      Path processed = source == null ? fromProcessor(printed, real) : null;
      if (processed != null) {
        source = processed;
      }
      boolean error = diagnostic.error() || warningsAsErrors;
      // Generated code's warnings are the generator's; an error still fails the compile.
      if (source == null
          || (!error && (processed != null || source.toString().matches(generated)))) {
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

    // A source an annotation processor wrote, under its output directory as given, or null.
    private @Nullable Path fromProcessor(Path printed, Path real) {
      if (processorOutput == null) {
        return null;
      }
      if (printed.startsWith(processorOutput)) {
        return printed;
      }
      Path realOutput = realProcessorOutput;
      if (realOutput == null) {
        // Kept once it resolves: until the directory exists, nothing printed can be under it.
        realOutput = realOrNull(processorOutput);
        if (realOutput == null) {
          return null;
        }
        realProcessorOutput = realOutput;
      }
      return real.startsWith(realOutput)
          ? processorOutput.resolve(realOutput.relativize(real))
          : null;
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
      Path real = realOrNull(path);
      return real == null ? path : real;
    }

    private static @Nullable Path realOrNull(Path path) {
      try {
        return path.toRealPath();
      } catch (IOException e) {
        return null;
      }
    }
  }

  /**
   * Why a compile that only warned failed, and where the warnings are.
   *
   * @param warnings how many warnings the compile reported
   * @param warningsAsErrors whether {@code errorProne.warningsAsErrors} failed it, rather than
   *     {@code -Werror} in the compile's own arguments
   * @param findingsFile the findings file, relative to the root project
   * @return the message, ending with its troubleshooting link
   */
  public static String warningsFailMessage(
      long warnings, boolean warningsAsErrors, String findingsFile) {
    return Troubleshooting.WARNINGS_FAIL.after(
        "Compilation reported "
            + warnings
            + (warnings == 1 ? " warning" : " warnings")
            + (warningsAsErrors
                ? ", and sterling.errorProne.warningsAsErrors is on."
                : ", and its compiler arguments have -Werror.")
            + " They are listed above and in "
            + findingsFile
            + ".");
  }
}
