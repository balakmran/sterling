package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

/**
 * The {@code stlCovNewCode} task: verifies the coverage of the lines changed since a git reference.
 *
 * <p>It reads the lines changed since the merge base of {@code coverage.newCodeFrom} and {@code
 * HEAD} ({@link ChangedLines}) and sums the instructions and branches JaCoCo's XML report has for
 * them ({@link NewCodeCoverage}). The result must meet {@code coverage.instruction} and {@code
 * coverage.branch}. Lines without code, such as comments and imports, count for nothing, and a
 * change with no line of code passes, unless main has code and no test ran. With {@code
 * coverage.instructionFloor} set, the whole project's instruction coverage must also reach it.
 *
 * <p>On failure it prints the measurements, then up to {@value #TOP} changed lines that aren't
 * covered, each as {@code src/main/java/com/example/Foo.java:42 [JaCoCo:INSTRUCTION] new line not
 * covered} or {@code [JaCoCo:BRANCH] new line: 1 of 2 branches missed}, at error level.
 *
 * <p>The task reads git, which isn't a task input, so it never counts as up to date. A reference
 * git can't find, a clone without history back to the merge base and a directory outside a work
 * tree fail it with a message that says how to fix it.
 */
@UntrackedTask(because = "It reads git state, which isn't a task input.")
public abstract class CoverageNewCodeTask extends DefaultTask {
  /** The most uncovered lines printed. */
  public static final int TOP = 50;

  /** Creates the task. Sterling registers it as {@code stlCovNewCode}; Gradle instantiates it. */
  public CoverageNewCodeTask() {}

  /**
   * {@code jacocoTestReport}'s XML report. It's missing when the build left the tests out, as
   * {@code -x test} does, or main has no classes.
   *
   * @return the XML report
   */
  @Internal
  public abstract RegularFileProperty getXmlReport();

  /**
   * Main's source directories, to find the file a report's source path names.
   *
   * @return the source directories
   */
  @Internal
  public abstract ConfigurableFileCollection getSourceDirectories();

  /**
   * The project's directory, from which the git work tree is found.
   *
   * @return the project directory
   */
  @Internal
  public abstract DirectoryProperty getProjectDirectory();

  /**
   * The root project's directory, which printed paths are relative to.
   *
   * @return the root project directory
   */
  @Internal
  public abstract DirectoryProperty getRootDirectory();

  /**
   * The git reference the new code is measured from.
   *
   * @return the reference
   */
  @Input
  public abstract Property<String> getNewCodeFrom();

  /**
   * The project's display name, such as {@code project ':api'}, which the Problems API findings
   * name so a multi-module report says which project fell short.
   *
   * @return the project's display name
   */
  @Internal
  public abstract Property<String> getProjectName();

  /**
   * The minimum instruction coverage of new code, in percent.
   *
   * @return the instruction threshold
   */
  @Input
  public abstract Property<Integer> getInstruction();

  /**
   * The minimum branch coverage of new code, in percent.
   *
   * @return the branch threshold
   */
  @Input
  public abstract Property<Integer> getBranch();

  /**
   * The minimum instruction coverage of the whole project, in percent, if any.
   *
   * @return the floor
   */
  @Input
  @Optional
  public abstract Property<Integer> getInstructionFloor();

  /**
   * Gradle's object factory, which instantiates the Problems API reporter.
   *
   * @return the object factory
   */
  @Inject
  protected abstract ObjectFactory getObjects();

  /**
   * Where the findings go for the findings file: rewritten on every run, empty when it passes.
   *
   * @return the part file
   */
  @Internal
  public abstract RegularFileProperty getFindingsPart();

  /**
   * Verifies the coverage of the changed lines, and writes what fell short for the findings file.
   */
  @TaskAction
  public void verify() {
    List<FileFinding> part = new ArrayList<>();
    try {
      verify(part);
    } catch (GradleException e) {
      // No test, no report or a reference git can't find: unmeasured coverage is a finding too.
      if (part.isEmpty()) {
        part.add(
            new FileFinding(
                "JaCoCo", null, "error", null, null, String.valueOf(e.getMessage()), getPath()));
      }
      throw e;
    } finally {
      FileFinding.write(getFindingsPart().get().getAsFile().toPath(), part);
    }
  }

  private void verify(List<FileFinding> part) {
    String ref = getNewCodeFrom().get();
    ChangedLines.Result changed = ChangedLines.since(getProjectDirectory().get().getAsFile(), ref);
    String title =
        "New code since " + ref + " (merge base " + changed.mergeBase().substring(0, 7) + ")";
    Function<String, @Nullable String> repositoryPath =
        repositoryPaths(changed.workTree(), List.copyOf(getSourceDirectories().getFiles()));

    File xml = getXmlReport().isPresent() ? getXmlReport().get().getAsFile() : null;
    if (xml == null || !xml.isFile()) {
      // Thresholds of 0 can't fail, so a missing report has nothing to enforce.
      if (getInstruction().get() == 0 && getBranch().get() == 0) {
        getLogger().lifecycle(title + ": no coverage report, and both thresholds are 0");
        return;
      }
      if (changesSources(changed)) {
        throw new GradleException(noReportMessage(ref));
      }
      getLogger().lifecycle(title + ": no changed lines with code");
      return;
    }
    Element report = Xml.parseReport(xml, "JaCoCo").getDocumentElement();
    // Whatever changed: deleting every test changes no line of main. The floor counts as a
    // threshold here, so a module with only a floor gets the same hint.
    int untestedInstruction = Math.max(getInstruction().get(), getInstructionFloor().getOrElse(0));
    if (CoverageSummaryTask.untested(report, untestedInstruction, getBranch().get())) {
      throw new GradleException(CoverageSummaryTask.NO_TESTS);
    }
    NewCodeCoverage.Result result =
        NewCodeCoverage.measure(report, changed.lines(), repositoryPath);
    int instruction = getInstruction().get();
    int branch = getBranch().get();
    // Checked whatever changed: deleting tests changes no line of main.
    Floor floor = Floor.of(report, getInstructionFloor().getOrNull());

    boolean instructionBelow = !result.nothingToMeasure() && result.instructionBelow(instruction);
    boolean branchBelow = !result.nothingToMeasure() && result.branchBelow(branch);
    boolean newCodeBelow = instructionBelow || branchBelow;
    boolean floorBelow = floor != null && floor.below();
    List<Finding> findings = new ArrayList<>();
    if (newCodeBelow) {
      // Both sides resolved: JGit takes a linked worktree's path from git, not from the project.
      Path root = real(getRootDirectory().get().getAsFile().toPath());
      Function<NewCodeCoverage.Uncovered, String> shown =
          line ->
              SourcePaths.relative(
                  root, real(changed.workTree().toPath().resolve(line.path())).toFile());
      failureLines(title, result, instruction, branch, instructionBelow, branchBelow, shown)
          .forEach(getLogger()::error);
      findings.addAll(
          findings(
              title + " in " + getProjectName().get(),
              result,
              instruction,
              branch,
              instructionBelow,
              branchBelow,
              changed));
      Path projectDir = real(getProjectDirectory().get().getAsFile().toPath());
      part.addAll(
          fileFindings(
              title,
              result,
              instruction,
              branch,
              instructionBelow,
              branchBelow,
              line ->
                  SourcePaths.relative(
                      projectDir, real(changed.workTree().toPath().resolve(line.path())).toFile()),
              getPath()));
    } else {
      getLogger()
          .lifecycle(
              title
                  + ": "
                  + (result.nothingToMeasure() ? "no changed lines with code" : summary(result)));
    }
    if (floor != null) {
      if (floorBelow) {
        getLogger().error(floor.line());
        findings.add(floor.finding(getProjectName().get()));
        File projectDir = getProjectDirectory().get().getAsFile();
        part.add(
            new FileFinding("JaCoCo", "INSTRUCTION", "error", null, null, floor.line(), getPath()));
        // Changed lines may all be covered: these files say where tests would raise the floor.
        part.addAll(
            CoverageSummaryTask.missedFiles(
                report,
                "INSTRUCTION",
                SourcePaths.resolver(projectDir, List.copyOf(getSourceDirectories().getFiles())),
                projectDir,
                getPath()));
      } else {
        getLogger().lifecycle(floor.line());
      }
    }
    if (!newCodeBelow && !floorBelow) {
      return;
    }
    ProblemReports.report(getObjects(), getLogger(), findings);
    List<String> reasons = new ArrayList<>();
    if (newCodeBelow) {
      reasons.add(
          "Coverage of the lines changed since "
              + ref
              + " is below the thresholds. The lines are listed above.");
    }
    if (floor != null && floorBelow) {
      reasons.add(floor.message());
    }
    throw new GradleException(String.join(" ", reasons));
  }

  /**
   * The whole project's instruction coverage against {@code coverage.instructionFloor}.
   *
   * @param percent the coverage, rounded down to one decimal place
   * @param covered the instructions covered
   * @param total all the instructions
   * @param minimum the floor, in percent
   */
  record Floor(BigDecimal percent, long covered, long total, int minimum) {
    /**
     * The whole project's instruction coverage from a report's totals.
     *
     * @param report the JaCoCo XML report's root element
     * @param minimum the floor, or null when it isn't set
     * @return the measurement, or null when there's no floor or no instruction to cover
     */
    static @Nullable Floor of(Element report, @Nullable Integer minimum) {
      if (minimum == null) {
        return null;
      }
      long[] counter = CoverageSummaryTask.counter(report, "INSTRUCTION");
      long total = counter[0] + counter[1];
      BigDecimal percent = NewCodeCoverage.Result.percent(counter[1], total);
      return percent == null ? null : new Floor(percent, counter[1], total, minimum);
    }

    boolean below() {
      return percent.compareTo(BigDecimal.valueOf(minimum)) < 0;
    }

    String line() {
      return "Whole project: instruction "
          + percent
          + "% ("
          + covered
          + " of "
          + total
          + "; "
          + (below() ? "below" : "meets")
          + " floor "
          + minimum
          + "%)";
    }

    String message() {
      return "The whole project's instruction coverage, "
          + percent
          + "%, is below coverage.instructionFloor, "
          + minimum
          + "%.";
    }

    Finding finding(String projectName) {
      return new Finding(
          "coverage-instruction-floor",
          "JaCoCo whole-project instruction coverage",
          "Whole project in "
              + projectName
              + ": instruction "
              + percent
              + "% (below floor "
              + minimum
              + "%)",
          null,
          0,
          null,
          true);
    }
  }

  // True when a changed file is under one of main's source directories, so a missing report
  // matters.
  private boolean changesSources(ChangedLines.Result changed) {
    Path tree = real(changed.workTree().toPath());
    for (File directory : getSourceDirectories().getFiles()) {
      Path base = real(directory.toPath());
      if (!base.startsWith(tree)) {
        continue;
      }
      String prefix = tree.relativize(base).toString().replace(File.separatorChar, '/');
      for (String path : changed.lines().keySet()) {
        if (prefix.isEmpty() || path.startsWith(prefix + "/")) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * The lines printed when new code is below a threshold.
   *
   * @param title the first words of the report, naming the reference and the merge base
   * @param result what the changed lines cover
   * @param instruction the instruction threshold, in percent
   * @param branch the branch threshold, in percent
   * @param instructionBelow whether instruction coverage is below its threshold
   * @param branchBelow whether branch coverage is below its threshold
   * @param shown the path to print for an uncovered line
   * @return the measurements, then at most {@value #TOP} uncovered lines, then how many more
   */
  static List<String> failureLines(
      String title,
      NewCodeCoverage.Result result,
      int instruction,
      int branch,
      boolean instructionBelow,
      boolean branchBelow,
      Function<NewCodeCoverage.Uncovered, String> shown) {
    List<String> lines = new ArrayList<>();
    lines.add(title + " is below the thresholds:");
    lines.add(
        measurement(
            "instruction",
            result.instructionPercent(),
            result.coveredInstructions(),
            result.totalInstructions(),
            instruction,
            instructionBelow));
    lines.add(
        measurement(
            "branch",
            result.branchPercent(),
            result.coveredBranches(),
            result.totalBranches(),
            branch,
            branchBelow));
    List<Listed> uncovered = listed(result, instructionBelow, branchBelow);
    for (Listed entry : uncovered.subList(0, Math.min(TOP, uncovered.size()))) {
      lines.add(entry.text(shown.apply(entry.line())));
    }
    if (uncovered.size() > TOP) {
      lines.add("... and " + (uncovered.size() - TOP) + " more");
    }
    return lines;
  }

  // An uncovered line to print, for one counter type below its threshold.
  private record Listed(NewCodeCoverage.Uncovered line, boolean branches) {
    String text(String path) {
      return path
          + ":"
          + line.line()
          + (branches
              ? " [JaCoCo:BRANCH] new line: "
                  + line.missedBranches()
                  + " of "
                  + line.branches()
                  + " branches missed"
              : " [JaCoCo:INSTRUCTION] new line not covered");
    }
  }

  // The uncovered lines for each counter type below its threshold, by line, instructions first.
  private static List<Listed> listed(
      NewCodeCoverage.Result result, boolean instructionBelow, boolean branchBelow) {
    List<Listed> listed = new ArrayList<>();
    for (NewCodeCoverage.Uncovered line : result.uncovered()) {
      if (instructionBelow && line.missedInstructions() > 0) {
        listed.add(new Listed(line, false));
      }
      if (branchBelow && line.missedBranches() > 0) {
        listed.add(new Listed(line, true));
      }
    }
    return listed;
  }

  private static String measurement(
      String name,
      @Nullable BigDecimal percent,
      long covered,
      long total,
      int minimum,
      boolean below) {
    if (percent == null) {
      return "  " + name + ": nothing to cover (minimum " + minimum + "%)";
    }
    return "  "
        + name
        + ": "
        + percent
        + "% ("
        + covered
        + " of "
        + total
        + "; "
        + (below ? "below" : "meets")
        + " minimum "
        + minimum
        + "%)";
  }

  private static String summary(NewCodeCoverage.Result result) {
    return part(
            "instruction",
            "instructions",
            result.instructionPercent(),
            result.coveredInstructions(),
            result.totalInstructions())
        + ", "
        + part(
            "branch",
            "branches",
            result.branchPercent(),
            result.coveredBranches(),
            result.totalBranches());
  }

  private static String part(
      String name, String plural, @Nullable BigDecimal percent, long covered, long total) {
    return percent == null
        ? "no " + plural
        : name + " " + percent + "% (" + covered + " of " + total + ")";
  }

  /**
   * New code's shortfall for the findings file: each measurement below its threshold, then every
   * uncovered line, not only those printed.
   *
   * @param title the first words of the report, naming the reference and the merge base
   * @param result what the changed lines cover
   * @param instruction the instruction threshold, in percent
   * @param branch the branch threshold, in percent
   * @param instructionBelow whether instruction coverage is below its threshold
   * @param branchBelow whether branch coverage is below its threshold
   * @param shown the path of an uncovered line's file, relative to the module
   * @param task the path of this task
   * @return the findings
   */
  static List<FileFinding> fileFindings(
      String title,
      NewCodeCoverage.Result result,
      int instruction,
      int branch,
      boolean instructionBelow,
      boolean branchBelow,
      Function<NewCodeCoverage.Uncovered, String> shown,
      String task) {
    List<FileFinding> findings = new ArrayList<>();
    if (instructionBelow) {
      findings.add(
          new FileFinding(
              "JaCoCo",
              "INSTRUCTION",
              "error",
              null,
              null,
              title
                  + ": instruction "
                  + result.instructionPercent()
                  + "% (below minimum "
                  + instruction
                  + "%)",
              task));
    }
    if (branchBelow) {
      findings.add(
          new FileFinding(
              "JaCoCo",
              "BRANCH",
              "error",
              null,
              null,
              title + ": branch " + result.branchPercent() + "% (below minimum " + branch + "%)",
              task));
    }
    for (Listed entry : listed(result, instructionBelow, branchBelow)) {
      NewCodeCoverage.Uncovered line = entry.line();
      findings.add(
          new FileFinding(
              "JaCoCo",
              entry.branches() ? "BRANCH" : "INSTRUCTION",
              "error",
              shown.apply(line),
              line.line(),
              entry.branches()
                  ? "new line: "
                      + line.missedBranches()
                      + " of "
                      + line.branches()
                      + " branches missed"
                  : "new line not covered",
              task));
    }
    return findings;
  }

  private static List<Finding> findings(
      String title,
      NewCodeCoverage.Result result,
      int instruction,
      int branch,
      boolean instructionBelow,
      boolean branchBelow,
      ChangedLines.Result changed) {
    List<Finding> findings = new ArrayList<>();
    if (instructionBelow) {
      findings.add(
          new Finding(
              "coverage-new-code-instruction",
              "JaCoCo new-code instruction coverage",
              title
                  + ": instruction "
                  + result.instructionPercent()
                  + "% (below minimum "
                  + instruction
                  + "%)",
              null,
              0,
              null,
              true));
    }
    if (branchBelow) {
      findings.add(
          new Finding(
              "coverage-new-code-branch",
              "JaCoCo new-code branch coverage",
              title + ": branch " + result.branchPercent() + "% (below minimum " + branch + "%)",
              null,
              0,
              null,
              true));
    }
    List<Listed> uncovered = listed(result, instructionBelow, branchBelow);
    for (Listed entry : uncovered.subList(0, Math.min(TOP, uncovered.size()))) {
      NewCodeCoverage.Uncovered line = entry.line();
      File source = new File(changed.workTree(), line.path());
      findings.add(
          new Finding(
              entry.branches()
                  ? "coverage-new-code-missed-branches"
                  : "coverage-new-code-missed-line",
              entry.branches()
                  ? "JaCoCo missed branches on a new line"
                  : "JaCoCo uncovered new line",
              entry.branches()
                  ? line.missedBranches() + " of " + line.branches() + " branches missed"
                  : "new line not covered",
              source.isFile() ? source.getAbsolutePath() : null,
              line.line(),
              null,
              false));
    }
    return findings;
  }

  // The repository path of a package-relative source path, or null when no source directory has
  // the file or the file isn't in the work tree.
  private static Function<String, @Nullable String> repositoryPaths(
      File workTree, List<File> directories) {
    Path tree = real(workTree.toPath());
    return sourcePath -> {
      for (File directory : directories) {
        File source = new File(directory, sourcePath);
        if (source.isFile()) {
          Path file = real(source.toPath());
          return file.startsWith(tree)
              ? tree.relativize(file).toString().replace(File.separatorChar, '/')
              : null;
        }
      }
      return null;
    };
  }

  // Symbolic links resolved, so a work tree reached through one still contains its files.
  private static Path real(Path path) {
    try {
      return path.toRealPath();
    } catch (IOException e) {
      return path.toAbsolutePath().normalize();
    }
  }

  /**
   * Why changed lines can't be measured without a coverage report, and what to check.
   *
   * @param ref the {@code coverage.newCodeFrom} reference
   * @return the message, ending with its troubleshooting link
   */
  public static String noReportMessage(String ref) {
    return Troubleshooting.NO_TESTS.after(
        "There is no coverage report, so the lines changed since "
            + ref
            + " can't be measured: no test ran with coverage. Run the tests, or check that"
            + " coverage.enabled and coverage.testTasks match the tests that run.");
  }
}
