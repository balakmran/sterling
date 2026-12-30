package dev.balakmran.sterling.internal;

import java.io.File;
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

  /** {@return the project's directory, from which the git work tree is found} */
  @Internal
  public abstract DirectoryProperty getProjectDirectory();

  /** {@return the root project's directory, which printed paths are relative to} */
  @Internal
  public abstract DirectoryProperty getRootDirectory();

  /** {@return the git reference the new code is measured from} */
  @Input
  public abstract Property<String> getNewCodeFrom();

  /**
   * {@return the project's display name, such as {@code project ':api'}, which the Problems API
   * findings name so a multi-module report says which project fell short}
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
      // A reference git can't find: unmeasured coverage is a finding too.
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

  // A finding about no file: newCode is false for one about the whole project.
  private FileFinding finding(@Nullable String rule, String message, boolean newCode) {
    return new FileFinding("JaCoCo", rule, "error", null, null, message, getPath(), newCode);
  }

  private void verify(List<FileFinding> part) {
    String ref = getNewCodeFrom().get();
    ChangedLines.Result changed =
        ChangedLines.since(
            getProjectDirectory().get().getAsFile(),
            ref,
            "sterling.coverage.newCodeFrom",
            ChangedLines.JAVA,
            getSourceDirectories().getFiles());
    String title =
        "New code since " + ref + " (merge base " + changed.mergeBase().substring(0, 7) + ")";
    Function<String, @Nullable String> repositoryPath =
        RepositoryPaths.ofSources(
            changed.workTree(), List.copyOf(getSourceDirectories().getFiles()));

    File xml = getXmlReport().isPresent() ? getXmlReport().get().getAsFile() : null;
    if (xml == null || !xml.isFile()) {
      // Thresholds of 0 can't fail, so a missing report has nothing to enforce.
      if (getInstruction().get() == 0 && getBranch().get() == 0) {
        getLogger().lifecycle(title + ": no coverage report, and both thresholds are 0");
        return;
      }
      if (changesSources(changed)) {
        part.add(finding(null, noReportMessage(ref), true));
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
      part.add(finding(null, CoverageSummaryTask.NO_TESTS, false));
      throw new GradleException(CoverageSummaryTask.NO_TESTS);
    }
    NewCodeCoverage.Result result =
        NewCodeCoverage.measure(report, changed.lines(), repositoryPath);
    int instruction = getInstruction().get();
    int branch = getBranch().get();
    // Checked whatever changed: deleting tests changes no line of main.
    Floor floor = Floor.of(report, getInstructionFloor().getOrNull());

    boolean newCodeBelow = result.instructionBelow(instruction) || result.branchBelow(branch);
    boolean floorBelow = floor != null && floor.below();
    List<Finding> findings = new ArrayList<>();
    if (newCodeBelow) {
      // Both sides resolved: JGit takes a linked worktree's path from git, not from the project.
      Path root = RepositoryPaths.real(getRootDirectory().get().getAsFile().toPath());
      Function<NewCodeCoverage.Uncovered, String> shown =
          line ->
              SourcePaths.relative(
                  root,
                  RepositoryPaths.real(changed.workTree().toPath().resolve(line.path())).toFile());
      failureLines(title, result, instruction, branch, shown).forEach(getLogger()::error);
      findings.addAll(
          findings(title + " in " + getProjectName().get(), result, instruction, branch, changed));
      Path projectDir = RepositoryPaths.real(getProjectDirectory().get().getAsFile().toPath());
      part.addAll(
          fileFindings(
              title,
              result,
              instruction,
              branch,
              line ->
                  SourcePaths.relative(
                      projectDir,
                      RepositoryPaths.real(changed.workTree().toPath().resolve(line.path()))
                          .toFile()),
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
        part.add(finding("INSTRUCTION", floor.line(), false));
        // Changed lines may all be covered: these files say where tests would raise the floor.
        CoverageSummaryTask.missedFiles(
                report,
                "INSTRUCTION",
                SourcePaths.resolver(projectDir, List.copyOf(getSourceDirectories().getFiles())),
                projectDir,
                getPath())
            .forEach(file -> part.add(file.judged(file.severity(), false)));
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
    Path tree = RepositoryPaths.real(changed.workTree().toPath());
    for (File directory : getSourceDirectories().getFiles()) {
      Path base = RepositoryPaths.real(directory.toPath());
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
   * @param shown the path to print for an uncovered line
   * @return the measurements, then at most {@value #TOP} uncovered lines, then how many more
   */
  static List<String> failureLines(
      String title,
      NewCodeCoverage.Result result,
      int instruction,
      int branch,
      Function<NewCodeCoverage.Uncovered, String> shown) {
    List<String> lines = new ArrayList<>();
    lines.add(title + " is below the thresholds:");
    List<Measurement> measurements = measurements(result, instruction, branch);
    measurements.forEach(measurement -> lines.add(measurement.line()));
    List<Listed> uncovered = listed(result, measurements);
    for (Listed entry : uncovered.subList(0, Math.min(TOP, uncovered.size()))) {
      lines.add(entry.text(shown.apply(entry.line())));
    }
    if (uncovered.size() > TOP) {
      lines.add("... and " + (uncovered.size() - TOP) + " more");
    }
    return lines;
  }

  // One counter of the changed lines against its threshold; the percentage is null without code.
  private record Measurement(
      String type,
      String name,
      @Nullable BigDecimal percent,
      long covered,
      long total,
      int minimum,
      boolean below) {
    String line() {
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

    String shortfall(String title) {
      return title + ": " + name + " " + percent + "% (below minimum " + minimum + "%)";
    }
  }

  // Both measurements, instructions first.
  private static List<Measurement> measurements(
      NewCodeCoverage.Result result, int instruction, int branch) {
    return List.of(
        new Measurement(
            "INSTRUCTION",
            "instruction",
            result.instructionPercent(),
            result.coveredInstructions(),
            result.totalInstructions(),
            instruction,
            result.instructionBelow(instruction)),
        new Measurement(
            "BRANCH",
            "branch",
            result.branchPercent(),
            result.coveredBranches(),
            result.totalBranches(),
            branch,
            result.branchBelow(branch)));
  }

  // An uncovered line to report, for one counter type below its threshold.
  private record Listed(NewCodeCoverage.Uncovered line, String type) {
    boolean branches() {
      return type.equals("BRANCH");
    }

    String message() {
      return branches() ? "new line: " + missedBranches() : "new line not covered";
    }

    String missedBranches() {
      return line.missedBranches() + " of " + line.branches() + " branches missed";
    }

    String text(String path) {
      return path + ":" + line.line() + " [JaCoCo:" + type + "] " + message();
    }
  }

  // The uncovered lines for each counter type below its threshold, by line, instructions first.
  private static List<Listed> listed(
      NewCodeCoverage.Result result, List<Measurement> measurements) {
    List<Listed> listed = new ArrayList<>();
    for (NewCodeCoverage.Uncovered line : result.uncovered()) {
      for (Measurement measurement : measurements) {
        Listed entry = new Listed(line, measurement.type());
        long missed = entry.branches() ? line.missedBranches() : line.missedInstructions();
        if (measurement.below() && missed > 0) {
          listed.add(entry);
        }
      }
    }
    return listed;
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
   * @param shown the path of an uncovered line's file, relative to the module
   * @param task the path of this task
   * @return the findings
   */
  static List<FileFinding> fileFindings(
      String title,
      NewCodeCoverage.Result result,
      int instruction,
      int branch,
      Function<NewCodeCoverage.Uncovered, String> shown,
      String task) {
    List<FileFinding> findings = new ArrayList<>();
    List<Measurement> measurements = measurements(result, instruction, branch);
    for (Measurement measurement : measurements) {
      if (measurement.below()) {
        String message = measurement.shortfall(title);
        findings.add(
            new FileFinding(
                "JaCoCo", measurement.type(), "error", null, null, message, task, true));
      }
    }
    for (Listed entry : listed(result, measurements)) {
      findings.add(
          new FileFinding(
              "JaCoCo",
              entry.type(),
              "error",
              shown.apply(entry.line()),
              entry.line().line(),
              entry.message(),
              task,
              true));
    }
    return findings;
  }

  private static List<Finding> findings(
      String title,
      NewCodeCoverage.Result result,
      int instruction,
      int branch,
      ChangedLines.Result changed) {
    List<Finding> findings = new ArrayList<>();
    List<Measurement> measurements = measurements(result, instruction, branch);
    for (Measurement measurement : measurements) {
      if (measurement.below()) {
        findings.add(
            new Finding(
                "coverage-new-code-" + measurement.name(),
                "JaCoCo new-code " + measurement.name() + " coverage",
                measurement.shortfall(title),
                null,
                0,
                null,
                true));
      }
    }
    List<Listed> uncovered = listed(result, measurements);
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
              entry.branches() ? entry.missedBranches() : entry.message(),
              source.isFile() ? source.getAbsolutePath() : null,
              line.line(),
              null,
              false));
    }
    return findings;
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
