package dev.balakmran.sterling.internal;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.jspecify.annotations.Nullable;

/**
 * The {@code stlLintNewCode} task: fails on compile findings on the lines changed since a git
 * reference.
 *
 * <p>With {@code errorProne.newCodeFrom} set, the compilations report Error Prone's and NullAway's
 * errors as warnings and never fail on a finding. This task then reads what they recorded ({@link
 * CompileFindings}) and fails on each finding that would have failed one ({@link CompileSeverity})
 * and is on new code ({@link CompileNewCode}). It can't be a compilation's own job: which lines are
 * new depends on git, which isn't a task input, so an up-to-date or cached compilation would pass
 * with a finding that has become new.
 *
 * <p>It prints each as {@code src/main/java/com/example/Foo.java:42 [NullAway:NullAway] message} at
 * error level, at most {@value NewCodeReport#LIMIT}, then how many there are elsewhere.
 */
@UntrackedTask(because = "It reads git state, which isn't a task input.")
public abstract class LintNewCodeTask extends DefaultTask {
  /** Creates the task. Sterling registers it as {@code stlLintNewCode}; Gradle instantiates it. */
  public LintNewCodeTask() {}

  /** {@return the git reference the new code is measured from} */
  @Input
  public abstract Property<String> getNewCodeFrom();

  /** {@return the names of the compile tasks whose findings count} */
  @Input
  public abstract SetProperty<String> getCompilations();

  /**
   * Where the compile tasks keep their findings, {@code build/sterling/compile/}.
   *
   * @return the directory
   */
  @Internal
  public abstract DirectoryProperty getCompileFindings();

  /**
   * The {@code errorProne.errorsAsWarnings} setting.
   *
   * @return whether errors are warnings
   */
  @Input
  public abstract Property<Boolean> getErrorsAsWarnings();

  /**
   * The {@code errorProne.warningsAsErrors} setting.
   *
   * @return whether warnings are errors
   */
  @Input
  public abstract Property<Boolean> getWarningsAsErrors();

  /**
   * Each compilation's own Error Prone severity flags, before its errors were demoted.
   *
   * @return the flags in the order Error Prone gets them, by compile task name
   */
  @Input
  public abstract MapProperty<String, List<String>> getSeverityFlags();

  /**
   * Each source set's compile task, by name, with its Java source directories.
   *
   * @return the source directories by compile task name
   */
  @Internal
  public abstract MapProperty<String, List<File>> getCompileSources();

  /** {@return the project's directory, from which the git work tree is found} */
  @Internal
  public abstract DirectoryProperty getProjectDirectory();

  /** {@return the root project's directory, which printed paths are relative to} */
  @Internal
  public abstract DirectoryProperty getRootDirectory();

  /** {@return the module's findings file, which the output names} */
  @Internal
  public abstract RegularFileProperty getFindingsFile();

  /**
   * Gradle's object factory, which instantiates the Problems API reporter.
   *
   * @return the object factory
   */
  @Inject
  protected abstract ObjectFactory getObjects();

  /** Fails on the findings on new code, after printing them. */
  @TaskAction
  public void verify() {
    File projectDir = getProjectDirectory().get().getAsFile();
    Path root = getRootDirectory().get().getAsFile().toPath();
    List<FileFinding> failing = failing(projectDir.toPath());
    if (failing.isEmpty() && getErrorsAsWarnings().get() && !anythingCanFail()) {
      // Errors are warnings and nothing overrides that, so a bad reference mustn't fail either.
      return;
    }
    String ref = getNewCodeFrom().get();
    ChangedLines.Result changed =
        ChangedLines.since(
            projectDir, ref, "sterling.errorProne.newCodeFrom", ChangedLines.JAVA, files(failing));
    CompileNewCode newCode = new CompileNewCode(changed, projectDir);

    List<FileFinding> fresh = new ArrayList<>();
    int elsewhere = 0;
    for (FileFinding finding : failing) {
      if (newCode.isNew(finding)) {
        fresh.add(finding);
      } else {
        elsewhere++;
      }
    }

    String file = SourcePaths.relative(root, getFindingsFile().get().getAsFile());
    String summary = NewCodeReport.summary(ref, changed.mergeBase(), fresh.size(), elsewhere, file);
    if (fresh.isEmpty()) {
      getLogger().lifecycle(summary);
      return;
    }
    List<String> lines = fresh.stream().map(finding -> line(finding, projectDir, root)).toList();
    NewCodeReport.lines(lines, file).forEach(getLogger()::error);
    getLogger().error(summary);
    ProblemReports.report(
        getObjects(),
        getLogger(),
        fresh.stream().map(finding -> problem(finding, projectDir)).toList());
    throw new GradleException(NewCodeReport.failure(ref, fresh.size()));
  }

  private Set<File> files(List<FileFinding> findings) {
    File projectDir = getProjectDirectory().get().getAsFile();
    Set<File> files = new HashSet<>();
    for (FileFinding finding : findings) {
      String file = finding.file();
      if (file != null) {
        files.add(SourcePaths.file(projectDir, file));
      }
    }
    return files;
  }

  // Whether a compilation has a -Werror or an error severity that errorsAsWarnings leaves alone.
  private boolean anythingCanFail() {
    return getCompilations().get().stream()
        .anyMatch(compilation -> severity(compilation).canFail(ownWerror(state(compilation))));
  }

  private CompileSeverity severity(String compilation) {
    return new CompileSeverity(
        getWarningsAsErrors().get(), getSeverityFlags().get().getOrDefault(compilation, List.of()));
  }

  private Path state(String compilation) {
    return getCompileFindings().get().dir(compilation).getAsFile().toPath();
  }

  private static boolean ownWerror(Path state) {
    return CompileFindings.ownWerror(CompileFindings.recordedSettings(state));
  }

  // What would fail a compilation without newCodeFrom, in the findings file's order.
  private List<FileFinding> failing(Path projectDir) {
    List<FileFinding> failing = new ArrayList<>();
    for (String compilation : new TreeSet<>(getCompilations().get())) {
      CompileSeverity severity = severity(compilation);
      Path state = state(compilation);
      boolean ownWerror = ownWerror(state);
      CompileFindings.current(
              state, projectDir, getCompileSources().get().getOrDefault(compilation, List.of()))
          .stream()
          .filter(finding -> severity.fails(finding, ownWerror))
          .forEach(failing::add);
    }
    // javac prints some diagnostics twice.
    return failing.stream().distinct().sorted(FileFinding.ORDER).toList();
  }

  /**
   * A compile finding as the console shows it, in Sterling's console format.
   *
   * @param finding the finding
   * @param projectDir the module's directory, which its path is relative to
   * @param root the root project's directory, which the printed path is relative to
   * @return the line; a javac warning without a lint key has the rule {@code warning}
   */
  static String line(FileFinding finding, File projectDir, Path root) {
    File source = source(finding, projectDir);
    String shown = source == null ? "unknown" : SourcePaths.relative(root, source);
    return shown
        + (finding.line() == null ? "" : ":" + finding.line())
        + " ["
        + finding.tool()
        + ":"
        + rule(finding)
        + "] "
        + finding.message();
  }

  private static String rule(FileFinding finding) {
    String rule = finding.rule();
    return rule == null ? finding.severity() : rule;
  }

  private static @Nullable File source(FileFinding finding, File projectDir) {
    String file = finding.file();
    return file == null ? null : SourcePaths.file(projectDir, file);
  }

  private static Finding problem(FileFinding finding, File projectDir) {
    String rule = rule(finding);
    File source = source(finding, projectDir);
    Integer line = finding.line();
    return new Finding(
        // A Gradle problem name: UnusedVariable becomes unused-variable.
        rule.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "-").toLowerCase(Locale.ROOT),
        finding.tool().equals("javac") ? "javac " + rule : rule,
        finding.message(),
        source == null ? null : source.getAbsolutePath(),
        line == null ? 0 : line,
        null,
        true);
  }
}
