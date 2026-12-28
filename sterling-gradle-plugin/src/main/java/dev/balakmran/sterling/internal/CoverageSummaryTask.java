package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.DefaultTask;
import org.gradle.api.Task;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFile;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.w3c.dom.Element;

/**
 * The {@code stlCovSummary} task: prints the coverage shortfall when the verification fails.
 *
 * <p>It finalizes {@code jacocoTestCoverageVerification} and reads {@code jacocoTestReport}'s XML
 * report, which covers the same classes. It prints the measured instruction and branch coverage
 * against the thresholds, then, for each measurement below its threshold, the {@value #TOP} source
 * files with the most missed instructions or branches, each as {@code
 * src/main/java/com/example/Foo.java [JaCoCo:INSTRUCTION] 12 of 40 missed} or {@code
 * [JaCoCo:BRANCH]}, at error level. The path is the source file's, relative to the root project; a
 * class whose source isn't found keeps the package path JaCoCo reports.
 *
 * <p>It prints only when the verification failed. The verification's first action writes a marker
 * file and its last action deletes it ({@link #markFailed}, {@link #clearFailed}), so the marker is
 * left only when the verification threw. It never fails the build itself.
 */
@UntrackedTask(because = "It only prints the coverage of a report.")
public abstract class CoverageSummaryTask extends DefaultTask {
  /** The most source files printed. */
  public static final int TOP = 10;

  /** What to do when code has no tests: the last line of the failure, with its link. */
  public static final String NO_TESTS =
      Troubleshooting.NO_TESTS.after(
          "No test ran with coverage. Add a test or, if another module tests this one, name it"
              + " with dependencies { sterlingTestedBy(project(\":...\")) }. To stop checking"
              + " coverage here, set sterling { coverage { enabled = false } }.");

  /** Creates the task. Sterling registers it as {@code stlCovSummary}; Gradle instantiates it. */
  public CoverageSummaryTask() {}

  /**
   * An {@code onlyIf} condition: the XML report exists. A tool skips its report when it has nothing
   * to analyse.
   *
   * @return the condition
   */
  public static Spec<Task> reportExists() {
    return new ReportExists();
  }

  /**
   * {@code jacocoTestReport}'s XML report.
   *
   * @return the XML report
   */
  @InputFile
  @PathSensitive(PathSensitivity.NONE)
  public abstract RegularFileProperty getXmlReport();

  /**
   * The marker the verification leaves when it fails.
   *
   * @return the marker file
   */
  @Internal
  public abstract RegularFileProperty getFailedMarker();

  /**
   * Main's source directories, to turn a class's package-relative source path into a file path.
   *
   * @return the source directories
   */
  @Internal
  public abstract ConfigurableFileCollection getSourceDirectories();

  /**
   * The root project's directory, which printed paths are relative to.
   *
   * @return the root project directory
   */
  @Internal
  public abstract DirectoryProperty getRootDirectory();

  /**
   * The project's display name, such as {@code project ':api'}, which the Problems API findings
   * name so a multi-module report says which project fell short.
   *
   * @return the project's display name
   */
  @Internal
  public abstract Property<String> getProjectName();

  /**
   * The minimum instruction coverage, in percent.
   *
   * @return the instruction threshold
   */
  @Input
  public abstract Property<Integer> getInstruction();

  /**
   * The minimum branch coverage, in percent.
   *
   * @return the branch threshold
   */
  @Input
  public abstract Property<Integer> getBranch();

  /**
   * Gradle's object factory, which instantiates the Problems API reporter.
   *
   * @return the object factory
   */
  @Inject
  protected abstract ObjectFactory getObjects();

  /**
   * Where the shortfall goes for the findings file: rewritten on every run, empty when the
   * verification passed.
   *
   * @return the part file
   */
  @Internal
  public abstract RegularFileProperty getFindingsPart();

  /**
   * The module's directory, which the findings file's paths are relative to.
   *
   * @return the project directory
   */
  @Internal
  public abstract DirectoryProperty getProjectDirectory();

  /**
   * The path of the verification task, which the findings name as the task that found them.
   *
   * @return the task path
   */
  @Input
  public abstract Property<String> getVerificationPath();

  /**
   * Prints the summary if the verification failed, reports it through Gradle's Problems API, and
   * removes its marker.
   */
  @TaskAction
  public void print() {
    File marker = getFailedMarker().get().getAsFile();
    if (!marker.exists()) {
      FileFinding.write(getFindingsPart().get().getAsFile().toPath(), List.of());
      return;
    }
    // Consumed here, so a later run where the verification doesn't run prints nothing.
    try {
      Files.delete(marker.toPath());
    } catch (IOException e) {
      throw FileErrors.of("Couldn't delete " + marker, e);
    }
    Element report =
        Xml.parseReport(getXmlReport().get().getAsFile(), "JaCoCo").getDocumentElement();
    var path =
        SourcePaths.resolver(
            getRootDirectory().get().getAsFile(), List.copyOf(getSourceDirectories().getFiles()));
    render(report, getInstruction().get(), getBranch().get(), path).forEach(getLogger()::error);
    if (untested(report, getInstruction().get(), getBranch().get())) {
      getLogger().error(NO_TESTS);
    }
    FileFinding.write(
        getFindingsPart().get().getAsFile().toPath(),
        fileFindings(
            report,
            getInstruction().get(),
            getBranch().get(),
            SourcePaths.resolver(
                getProjectDirectory().get().getAsFile(),
                List.copyOf(getSourceDirectories().getFiles())),
            getProjectDirectory().get().getAsFile(),
            getVerificationPath().get()));
    ProblemReports.report(
        getObjects(),
        getLogger(),
        findings(
            report,
            getInstruction().get(),
            getBranch().get(),
            path,
            getRootDirectory().get().getAsFile(),
            getProjectName().get()));
  }

  /**
   * The lines printed for a report.
   *
   * @param report the report's {@code <report>} element
   * @param instruction the instruction threshold, in percent
   * @param branch the branch threshold, in percent
   * @param path turns a source path relative to a source directory, such as {@code
   *     com/example/Foo.java}, into the path to print; one it can't place stays as it is
   * @return the measurements, then up to {@value #TOP} source files with missed instructions when
   *     instruction coverage is below its threshold, and up to {@value #TOP} with missed branches
   *     when branch coverage is; or nothing when neither measurement is below its threshold
   */
  public static List<String> render(
      Element report, int instruction, int branch, Function<String, String> path) {
    String instructionLine = measurement(report, "INSTRUCTION", "instruction", instruction);
    String branchLine = measurement(report, "BRANCH", "branch", branch);
    // The verification failed for another reason, which its own error already says.
    if (!instructionLine.contains("(below ") && !branchLine.contains("(below ")) {
      return List.of();
    }
    List<String> lines = new ArrayList<>();
    lines.add("Coverage is below the thresholds:");
    lines.add(instructionLine);
    lines.add(branchLine);

    for (String type : shortfalls(instructionLine, branchLine)) {
      for (Missed file : topMissed(report, type)) {
        lines.add(
            path.apply(file.file())
                + " [JaCoCo:"
                + type
                + "] "
                + file.missed()
                + " of "
                + file.total()
                + " missed");
      }
    }
    return List.copyOf(lines);
  }

  /**
   * Whether a report falls short because no test ran: it has no test session, and code that the
   * thresholds require to be covered.
   *
   * @param report the report's {@code <report>} element
   * @param instruction the instruction threshold, in percent
   * @param branch the branch threshold, in percent
   * @return true when no test ran and a measurement is below its threshold
   */
  static boolean untested(Element report, int instruction, int branch) {
    return Xml.children(report, "sessioninfo").isEmpty()
        && !render(report, instruction, branch, path -> path).isEmpty();
  }

  // The counter types below their thresholds, instructions first.
  private static List<String> shortfalls(String instructionLine, String branchLine) {
    List<String> types = new ArrayList<>();
    if (instructionLine.contains("(below ")) {
      types.add("INSTRUCTION");
    }
    if (branchLine.contains("(below ")) {
      types.add("BRANCH");
    }
    return types;
  }

  // A source file with instructions or branches JaCoCo saw missed, by its package-relative path.
  private record Missed(String file, long missed, long total) {}

  // The source files with the most missed units of one counter type: at most TOP, most missed
  // first.
  private static List<Missed> topMissed(Element report, String type) {
    List<Missed> files = new ArrayList<>();
    for (Element pkg : Xml.children(report, "package")) {
      String prefix = pkg.getAttribute("name").isEmpty() ? "" : pkg.getAttribute("name") + "/";
      for (Element source : Xml.children(pkg, "sourcefile")) {
        long[] counter = counter(source, type);
        if (counter[0] > 0) {
          files.add(
              new Missed(
                  prefix + source.getAttribute("name"), counter[0], counter[0] + counter[1]));
        }
      }
    }
    return files.stream()
        .sorted(Comparator.comparingLong(Missed::missed).reversed().thenComparing(Missed::file))
        .limit(TOP)
        .toList();
  }

  /**
   * The shortfalls of a report, for the Problems API.
   *
   * @param report the report's {@code <report>} element
   * @param instruction the instruction threshold, in percent
   * @param branch the branch threshold, in percent
   * @param path turns a source path relative to a source directory into the path to print
   * @param root the root project's directory, which printed paths are relative to
   * @param project the project's display name, which each measurement's message ends with
   * @return one finding per measurement below its threshold, then one per file {@link #render}
   *     lists; nothing when neither measurement is below its threshold
   */
  static List<Finding> findings(
      Element report,
      int instruction,
      int branch,
      Function<String, String> path,
      File root,
      String project) {
    String instructionLine = measurement(report, "INSTRUCTION", "instruction", instruction);
    String branchLine = measurement(report, "BRANCH", "branch", branch);
    List<Finding> findings = new ArrayList<>();
    if (instructionLine.contains("(below ")) {
      findings.add(
          new Finding(
              "coverage-instruction",
              "JaCoCo instruction coverage",
              instructionLine.strip() + " in " + project,
              null,
              0,
              null,
              true));
    }
    if (branchLine.contains("(below ")) {
      findings.add(
          new Finding(
              "coverage-branch",
              "JaCoCo branch coverage",
              branchLine.strip() + " in " + project,
              null,
              0,
              null,
              true));
    }
    if (findings.isEmpty()) {
      return findings;
    }
    for (String type : shortfalls(instructionLine, branchLine)) {
      String units = type.equals("BRANCH") ? "branches" : "instructions";
      for (Missed file : topMissed(report, type)) {
        File source = SourcePaths.file(root, path.apply(file.file()));
        findings.add(
            new Finding(
                "coverage-missed-" + units,
                "JaCoCo missed " + units,
                file.missed() + " of " + file.total() + " " + units + " missed",
                source.isFile() ? source.getAbsolutePath() : null,
                0,
                null,
                false));
      }
    }
    return findings;
  }

  /**
   * The shortfall of a report for the findings file.
   *
   * @param report the report's {@code <report>} element
   * @param instruction the instruction threshold, in percent
   * @param branch the branch threshold, in percent
   * @param path turns a package-relative source path into one relative to the module
   * @param projectDir the module's directory
   * @param task the path of the verification task
   * @return each measurement below its threshold, then the files {@link #render} lists, then one
   *     with no rule when no test ran; nothing when neither measurement is below its threshold
   */
  static List<FileFinding> fileFindings(
      Element report,
      int instruction,
      int branch,
      Function<String, String> path,
      File projectDir,
      String task) {
    String instructionLine = measurement(report, "INSTRUCTION", "instruction", instruction);
    String branchLine = measurement(report, "BRANCH", "branch", branch);
    List<String> types = shortfalls(instructionLine, branchLine);
    List<FileFinding> findings = new ArrayList<>();
    for (String type : types) {
      String line = type.equals("BRANCH") ? branchLine : instructionLine;
      findings.add(new FileFinding("JaCoCo", type, "error", null, null, line.strip(), task));
    }
    for (String type : types) {
      findings.addAll(missedFiles(report, type, path, projectDir, task));
    }
    if (!types.isEmpty() && Xml.children(report, "sessioninfo").isEmpty()) {
      findings.add(new FileFinding("JaCoCo", null, "error", null, null, NO_TESTS, task));
    }
    return findings;
  }

  /**
   * The {@value #TOP} source files with the most missed units of one counter, for the findings
   * file.
   *
   * @param report the report's {@code <report>} element
   * @param type {@code INSTRUCTION} or {@code BRANCH}
   * @param path turns a package-relative source path into one relative to the module
   * @param projectDir the module's directory
   * @param task the path of the task that found them
   * @return one finding per file, most missed first; a file whose source isn't found has none
   */
  static List<FileFinding> missedFiles(
      Element report, String type, Function<String, String> path, File projectDir, String task) {
    String units = type.equals("BRANCH") ? "branches" : "instructions";
    List<FileFinding> findings = new ArrayList<>();
    for (Missed file : topMissed(report, type)) {
      String shown = path.apply(file.file());
      boolean found = SourcePaths.file(projectDir, shown).isFile();
      findings.add(
          new FileFinding(
              "JaCoCo",
              type,
              "error",
              found ? shown : null,
              null,
              (found ? "" : file.file() + ": ")
                  + file.missed()
                  + " of "
                  + file.total()
                  + " "
                  + units
                  + " missed",
              task));
    }
    return findings;
  }

  private static String measurement(Element report, String type, String name, int minimum) {
    long[] counter = counter(report, type);
    long total = counter[0] + counter[1];
    if (total == 0) {
      return "  " + name + ": nothing to cover (minimum " + minimum + "%)";
    }
    // Rounded down, so a value just under the threshold never prints as equal to it.
    BigDecimal percent =
        BigDecimal.valueOf(counter[1] * 100)
            .divide(BigDecimal.valueOf(total), 1, RoundingMode.FLOOR);
    String verdict = percent.compareTo(BigDecimal.valueOf(minimum)) < 0 ? "below" : "meets";
    return "  " + name + ": " + percent + "% (" + verdict + " minimum " + minimum + "%)";
  }

  // {missed, covered} from an element's own <counter type="...">, or zeros.
  static long[] counter(Element parent, String type) {
    for (Element counter : Xml.children(parent, "counter")) {
      if (type.equals(counter.getAttribute("type"))) {
        return new long[] {
          Long.parseLong(counter.getAttribute("missed")),
          Long.parseLong(counter.getAttribute("covered"))
        };
      }
    }
    return new long[] {0, 0};
  }

  /**
   * The verification's first action: writes the marker, which stays if the verification fails.
   *
   * @param marker the marker file
   * @return the action
   */
  public static Action<Task> markFailed(Provider<RegularFile> marker) {
    return new Marker(marker, true);
  }

  /**
   * The verification's last action, which runs only when it passed: deletes the marker.
   *
   * @param marker the marker file
   * @return the action
   */
  public static Action<Task> clearFailed(Provider<RegularFile> marker) {
    return new Marker(marker, false);
  }

  // Classes rather than lambdas, so the configuration cache can store them.
  private static final class ReportExists implements Spec<Task> {
    @Override
    public boolean isSatisfiedBy(Task task) {
      return ((CoverageSummaryTask) task).getXmlReport().get().getAsFile().isFile();
    }
  }

  private static final class Marker implements Action<Task> {
    // Resolved when the action runs, so a later change to the build directory is seen.
    private final Provider<RegularFile> marker;
    private final boolean write;

    Marker(Provider<RegularFile> marker, boolean write) {
      this.marker = marker;
      this.write = write;
    }

    @Override
    public void execute(Task task) {
      File file = marker.get().getAsFile();
      try {
        if (write) {
          Path parent = file.toPath().getParent();
          if (parent != null) {
            Files.createDirectories(parent);
          }
          Files.writeString(file.toPath(), task.getPath() + " failed\n");
        } else {
          Files.deleteIfExists(file.toPath());
        }
      } catch (IOException e) {
        throw FileErrors.of("Couldn't " + (write ? "write " : "delete ") + file, e);
      }
    }
  }
}
