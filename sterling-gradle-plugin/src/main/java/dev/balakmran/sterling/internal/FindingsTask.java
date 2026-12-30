package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.Nullable;

/**
 * Writes a module's findings file, {@code build/sterling/findings.json}, from what each tool's task
 * kept under {@code build/sterling/} and from SpotBugs' XML report.
 *
 * <p>It finalizes every task that finds something, and {@code stlToolchainCheck}, so the file is
 * written when the gate fails, with or without {@code --continue}, also in a module whose compile
 * didn't run because another module's failed. A task that didn't run keeps its last run's findings;
 * a compile's are marked {@code stale} when this build's severity settings could give them another
 * severity ({@link #stale}), as after a change of profile. Identical findings are written once.
 *
 * <p>A source set's compile that has sources but has never run, as when another module's failure
 * skipped it in the first build, is listed in {@code notCompiled}: its findings aren't known, which
 * an empty list alone wouldn't say.
 */
@DisableCachingByDefault(because = "Merging a few small files is faster than the cache")
public abstract class FindingsTask extends DefaultTask {
  /** The version of the findings file's schema. */
  public static final int SCHEMA_VERSION = 1;

  /** Creates the task. */
  public FindingsTask() {}

  /** {@return the project's path, such as {@code :core}} */
  @Input
  public abstract Property<String> getProjectPath();

  /**
   * The project's profile, written into the file.
   *
   * @return the profile's name, such as {@code STANDARD}
   */
  @Input
  public abstract Property<String> getProfile();

  /**
   * The {@code errorProne.errorsAsWarnings} setting now. A compile's findings made under other
   * severity settings can be stale.
   *
   * @return whether errors are warnings
   */
  @Input
  public abstract Property<Boolean> getErrorsAsWarnings();

  /**
   * The {@code errorProne.warningsAsErrors} setting now.
   *
   * @return whether warnings are errors
   */
  @Input
  public abstract Property<Boolean> getWarningsAsErrors();

  /**
   * Each compilation's own Error Prone severity flags, before its errors were demoted.
   *
   * @return the flags in the order Error Prone gets them, by compile task name; only for those
   *     {@code stlLintNewCode} judges
   */
  @Input
  public abstract MapProperty<String, List<String>> getSeverityFlags();

  /**
   * The compile tasks whose findings {@code stlLintNewCode} judges.
   *
   * @return the tasks' names; empty without {@code errorProne.newCodeFrom}
   */
  @Input
  public abstract SetProperty<String> getNewCodeCompilations();

  /** {@return the {@code errorProne.newCodeFrom} reference, if any} */
  @Input
  @Optional
  public abstract Property<String> getLintNewCodeFrom();

  /**
   * The {@code spotbugs.newCodeFrom} reference, if any.
   *
   * @return the reference; absent while SpotBugs is off
   */
  @Input
  @Optional
  public abstract Property<String> getBugsNewCodeFrom();

  /**
   * Sterling's version, written into the file.
   *
   * @return the version
   */
  @Input
  public abstract Property<String> getSterlingVersion();

  /**
   * Where the compile tasks keep their findings, {@code build/sterling/compile/}, with one
   * directory per task.
   *
   * @return the directory, which may not exist
   */
  @InputFiles
  @PathSensitive(PathSensitivity.RELATIVE)
  public abstract ConfigurableFileCollection getCompileFindings();

  /**
   * Each source set's compile task, by name, with its Java source directories.
   *
   * <p>Internal: read for a compile with no state under {@link #getCompileFindings()}, which the
   * task's inputs already track, to tell whether it has sources at all, and to tell which git
   * repositories have sources, when the task isn't up to date anyway.
   *
   * @return the source directories by compile task name
   */
  @Internal
  public abstract MapProperty<String, List<File>> getCompileSources();

  /**
   * The sources that moved between a compile's source directories since it ran.
   *
   * <p>No other input changes then, and the file has their paths.
   *
   * @return each one's path now, by the recorded one
   */
  @Input
  public Map<String, String> getMovedSources() {
    Path projectDir = getProjectDirectory().get().getAsFile().toPath();
    Map<String, String> moved = new TreeMap<>();
    for (File directory : getCompileFindings().getFiles()) {
      getCompileSources()
          .get()
          .forEach((name, sources) ->
              moved.putAll(
                  CompileFindings.moved(directory.toPath().resolve(name), projectDir, sources)));
    }
    return moved;
  }

  /**
   * Whether Error Prone runs: while it's off, the file holds none of its findings, nor NullAway's,
   * which runs inside it.
   *
   * @return the {@code errorProne.enabled} setting
   */
  @Input
  public abstract Property<Boolean> getErrorProneEnabled();

  /**
   * Whether NullAway runs: while it's off, the file holds none of its findings.
   *
   * @return true while NullAway and Error Prone are both on
   */
  @Input
  public abstract Property<Boolean> getNullAwayActive();

  /**
   * {@code spotbugsMain}'s XML report, which may not exist.
   *
   * @return the report
   */
  @InputFiles
  @PathSensitive(PathSensitivity.NONE)
  public abstract ConfigurableFileCollection getSpotbugsReport();

  /**
   * Main's source directories, to find the file a SpotBugs finding's source path names.
   *
   * @return the source directories
   */
  @Internal
  public abstract ConfigurableFileCollection getSourceDirectories();

  /** {@return the project's directory, which the file's paths are relative to} */
  @Internal
  public abstract DirectoryProperty getProjectDirectory();

  /**
   * The path of {@code spotbugsMain}, such as {@code :core:spotbugsMain}.
   *
   * @return the task path
   */
  @Input
  public abstract Property<String> getSpotbugsTask();

  /**
   * Whether SpotBugs runs: while it's off, the file holds none of its findings.
   *
   * @return the {@code spotbugs.enabled} setting
   */
  @Input
  public abstract Property<Boolean> getSpotbugsEnabled();

  /**
   * The whole project's coverage findings, which {@code stlCovSummary} writes.
   *
   * @return the part file, which may not exist
   */
  @InputFiles
  @PathSensitive(PathSensitivity.NONE)
  public abstract ConfigurableFileCollection getCoverageFindings();

  /**
   * New code's coverage findings, which {@code stlCovNewCode} writes.
   *
   * @return the part file, which may not exist
   */
  @InputFiles
  @PathSensitive(PathSensitivity.NONE)
  public abstract ConfigurableFileCollection getNewCodeFindings();

  /**
   * Whether coverage is verified: while it's off, the file holds none of its findings.
   *
   * @return the {@code coverage.enabled} setting
   */
  @Input
  public abstract Property<Boolean> getCoverageEnabled();

  /**
   * Whether coverage is verified on new code, which takes the findings of {@code stlCovNewCode}
   * rather than the whole project's.
   *
   * @return true while {@code coverage.newCodeFrom} is set
   */
  @Input
  public abstract Property<Boolean> getNewCodeOnly();

  /** {@return the findings file} */
  @OutputFile
  public abstract RegularFileProperty getOutput();

  /**
   * An {@code upToDateWhen} condition: the task doesn't read git, whose state isn't an input.
   *
   * <p>Coverage's reference doesn't count: {@code stlCovNewCode} reads git for it, and its findings
   * are an input.
   *
   * @return the condition
   */
  public static Spec<Task> readsNoGit() {
    return new ReadsNoGit();
  }

  // A class rather than a lambda, so the configuration cache can store it.
  private static final class ReadsNoGit implements Spec<Task> {
    @Override
    public boolean isSatisfiedBy(Task task) {
      FindingsTask findings = (FindingsTask) task;
      return findings.getNewCodeCompilations().get().isEmpty()
          && !findings.getBugsNewCodeFrom().isPresent();
    }
  }

  /** Writes the file. */
  @TaskAction
  public void write() {
    List<FileFinding> findings = new ArrayList<>();
    Set<FileFinding> stale = new HashSet<>();
    File projectDir = getProjectDirectory().get().getAsFile();
    boolean warningsAsErrors = getWarningsAsErrors().get();
    Map<String, List<String>> flags = getSeverityFlags().get();
    Set<String> newCodeCompilations = getNewCodeCompilations().get();
    ChangedLines.Result lintChanges =
        newCodeCompilations.isEmpty() ? null : changes(getLintNewCodeFrom().get());
    for (File directory : getCompileFindings().getFiles()) {
      File[] compiles = directory.listFiles(File::isDirectory);
      if (compiles != null) {
        for (File compile : compiles) {
          boolean newCodeOnly = newCodeCompilations.contains(compile.getName());
          String now =
              CompileFindings.settings(getErrorsAsWarnings().get(), warningsAsErrors, newCodeOnly);
          CompileSeverity severity =
              new CompileSeverity(
                  warningsAsErrors, flags.getOrDefault(compile.getName(), List.of()));
          String recorded = CompileFindings.recordedSettings(compile.toPath());
          CompileNewCode newCode =
              lintChanges == null ? null : new CompileNewCode(lintChanges, projectDir);
          for (FileFinding found :
              CompileFindings.current(
                  compile.toPath(),
                  projectDir.toPath(),
                  getCompileSources().get().getOrDefault(compile.getName(), List.of()))) {
            FileFinding finding = newCodeOnly ? judged(found, severity, recorded, newCode) : found;
            findings.add(finding);
            if (stale(finding, recorded, now)) {
              stale.add(finding);
            }
          }
        }
      }
    }
    if (getSpotbugsEnabled().get()) {
      List<File> sources = List.copyOf(getSourceDirectories().getFiles());
      String ref = getBugsNewCodeFrom().getOrNull();
      ChangedLines.Result changes =
          // The same reference, as sterling.newCodeFrom sets it, is read once.
          lintChanges != null && getLintNewCodeFrom().get().equals(ref)
              ? lintChanges
              : ref == null ? null : changes(ref);
      SpotbugsNewCode newCode = changes == null ? null : new SpotbugsNewCode(changes, sources);
      for (File report : getSpotbugsReport().getFiles()) {
        if (report.isFile()) {
          findings.addAll(
              SpotbugsSummaryTask.fileFindings(
                  Xml.parseReport(report, "SpotBugs").getDocumentElement(),
                  projectDir,
                  sources,
                  getSpotbugsTask().get(),
                  newCode));
        }
      }
    }
    if (getCoverageEnabled().get()) {
      // Only the task that verifies coverage now: the other's part is from before the switch.
      var parts = getNewCodeOnly().get() ? getNewCodeFindings() : getCoverageFindings();
      for (File part : parts.getFiles()) {
        findings.addAll(FileFinding.read(part.toPath()));
      }
    }
    // A compile that didn't run since the tool was turned off still holds its findings.
    boolean errorProne = getErrorProneEnabled().get();
    boolean nullAway = getNullAwayActive().get();
    findings.removeIf(finding ->
        (finding.tool().equals("ErrorProne") && !errorProne)
            || (finding.tool().equals("NullAway") && !nullAway));
    // javac prints some diagnostics more than once, such as a [removal] in an annotated class.
    List<FileFinding> unique = findings.stream().distinct().sorted(FileFinding.ORDER).toList();
    write(getOutput().get().getAsFile().toPath(), unique, stale, notCompiled());
  }

  // Null when git can't be read: the task that gates new code fails then, and says why.
  private ChangedLines.@Nullable Result changes(String ref) {
    Set<File> sources = new HashSet<>(getSourceDirectories().getFiles());
    getCompileSources().get().values().forEach(sources::addAll);
    try {
      return ChangedLines.since(
          getProjectDirectory().get().getAsFile(), ref, "newCodeFrom", ChangedLines.JVM, sources);
    } catch (GradleException e) {
      getLogger().info("Which findings are new isn't known.", e);
      return null;
    }
  }

  /**
   * A compile finding as {@code stlLintNewCode} judges it.
   *
   * @param finding the finding as recorded
   * @param severity the severity settings
   * @param recorded the settings the compile ran under
   * @param newCode which findings are new, or null when git can't be read
   * @return the finding with its severity: an error stays one, since it failed the compile, and
   *     anything else is one only on new code
   */
  static FileFinding judged(
      FileFinding finding,
      CompileSeverity severity,
      String recorded,
      @Nullable CompileNewCode newCode) {
    Boolean isNew = newCode == null ? null : newCode.isNew(finding);
    boolean fails =
        !Boolean.FALSE.equals(isNew)
            && severity.fails(finding, CompileFindings.ownWerror(recorded));
    return finding.judged(fails || finding.severity().equals("error") ? "error" : "warning", isNew);
  }

  /**
   * Whether a compile finding's severity may not hold under this build's settings.
   *
   * <p>{@code warningsAsErrors} makes every compile finding an error, and {@code errorsAsWarnings}
   * every Error Prone and NullAway one a warning, so under either the severity is known: a finding
   * that already has it is fresh, as an error made under {@code STANDARD} is under {@code STRICT}.
   * Without either, each finding has its own severity, which the recorded one is only when the
   * compile ran without them too. {@code errorsAsWarnings} leaves javac's own severities alone.
   *
   * <p>A compile whose findings {@code stlLintNewCode} judged recorded what javac printed, so a
   * demoted error is a warning there: once {@code errorProne.newCodeFrom} is off, a warning may be
   * an error again. The other way round, only an error on an old line may have become a warning.
   *
   * @param finding the finding, already {@link #judged} when that applies now
   * @param recorded the settings the compile ran under, or an empty string when none were recorded
   * @param current this build's settings
   * @return true when the finding's severity may differ now
   */
  static boolean stale(FileFinding finding, String recorded, String current) {
    if (recorded.isEmpty() || recorded.equals(current)) {
      return false;
    }
    boolean error = finding.severity().equals("error");
    boolean javac = finding.tool().equals("javac");
    if (CompileFindings.newCodeOnly(recorded)) {
      if (error || CompileFindings.newCodeOnly(current)) {
        return false;
      }
      return on(current, "warningsAsErrors")
          || CompileFindings.ownWerror(recorded)
          || (!javac && !on(current, "errorsAsWarnings"));
    }
    if (CompileFindings.newCodeOnly(current)) {
      return error
          && (Boolean.FALSE.equals(finding.newCode())
              || (on(recorded, "warningsAsErrors") && !on(current, "warningsAsErrors"))
              || (!javac && on(current, "errorsAsWarnings")));
    }
    if (on(current, "warningsAsErrors")) {
      return !error;
    }
    if (!javac && on(current, "errorsAsWarnings")) {
      return error;
    }
    return on(recorded, "warningsAsErrors") || (!javac && on(recorded, "errorsAsWarnings"));
  }

  // A setting's value in what CompileFindings.settings wrote.
  private static boolean on(String settings, String name) {
    return settings.contains(name + "=true");
  }

  // Compile tasks with sources and no state: they never ran, so their findings aren't known.
  private List<String> notCompiled() {
    String project = getProjectPath().get();
    List<String> tasks = new ArrayList<>();
    new TreeMap<>(getCompileSources().get())
        .forEach((name, directories) -> {
          // Gradle creates the directory before the compile runs, and stlFix's compile records
          // nothing: only state a compile wrote counts.
          boolean ran =
              getCompileFindings().getFiles().stream()
                  .map(directory -> new File(directory, name).toPath())
                  .anyMatch(state ->
                      Files.isRegularFile(state.resolve(CompileFindings.FINDINGS))
                          || Files.isRegularFile(
                              state
                                  .resolve(CompileFindings.RUN)
                                  .resolve(CompileFindings.DIAGNOSTICS)));
          if (!ran && directories.stream().anyMatch(FindingsTask::hasJava)) {
            tasks.add((project.equals(":") ? "" : project) + ":" + name);
          }
        });
    return tasks;
  }

  private static boolean hasJava(File directory) {
    if (!directory.isDirectory()) {
      return false;
    }
    try (Stream<Path> files = Files.walk(directory.toPath())) {
      return files.anyMatch(file -> file.toString().endsWith(".java") && Files.isRegularFile(file));
    } catch (IOException e) {
      throw FileErrors.of("Couldn't list the sources in " + directory, e);
    }
  }

  private void write(
      Path file, List<FileFinding> findings, Set<FileFinding> stale, List<String> notCompiled) {
    Map<String, Object> header = new LinkedHashMap<>();
    header.put("schemaVersion", SCHEMA_VERSION);
    header.put("sterling", getSterlingVersion().get());
    header.put("project", getProjectPath().get());
    header.put("profile", getProfile().get());
    header.put("notCompiled", notCompiled);
    String json = Json.write(header);
    // One finding per line, so a reader that cuts long lines still sees each one.
    StringBuilder text = new StringBuilder(json.substring(0, json.length() - 1));
    text.append(",\"findings\":[");
    for (int i = 0; i < findings.size(); i++) {
      FileFinding finding = findings.get(i);
      Map<String, Object> entry = finding.toJson();
      entry.put("stale", stale.contains(finding));
      entry.put("newCode", finding.newCode());
      entry.put("helpUri", Rules.helpUri(finding.tool(), finding.rule()));
      text.append(i == 0 ? "\n" : ",\n").append(Json.write(entry));
    }
    text.append(findings.isEmpty() ? "]}\n" : "\n]}\n");
    try {
      Path parent = file.toAbsolutePath().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(file, text, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't write " + file, e);
    }
  }
}
