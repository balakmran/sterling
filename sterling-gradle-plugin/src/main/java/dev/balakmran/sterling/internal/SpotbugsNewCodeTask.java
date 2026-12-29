package dev.balakmran.sterling.internal;

import java.io.File;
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
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.w3c.dom.Element;

/**
 * The {@code stlBugsNewCode} task: fails on SpotBugs findings on the code changed since a git
 * reference.
 *
 * <p>With {@code spotbugs.newCodeFrom} set, {@code spotbugsMain} writes its report and doesn't fail
 * on a finding. This task reads that report and fails on the findings on new code ({@link
 * SpotbugsNewCode}). It prints them as {@code stlBugsSummary} does, at most {@value
 * NewCodeReport#LIMIT}, then how many there are elsewhere.
 */
@UntrackedTask(because = "It reads git state, which isn't a task input.")
public abstract class SpotbugsNewCodeTask extends DefaultTask {
  /** Creates the task. Sterling registers it as {@code stlBugsNewCode}; Gradle instantiates it. */
  public SpotbugsNewCodeTask() {}

  /**
   * The git reference the new code is measured from.
   *
   * @return the reference
   */
  @Input
  public abstract Property<String> getNewCodeFrom();

  /**
   * Whether the project has {@code spotbugsMain}'s failures ignored itself: the findings are then
   * printed, and nothing fails on them.
   *
   * @return the task's own {@code ignoreFailures}
   */
  @Input
  public abstract Property<Boolean> getIgnoreFailures();

  /**
   * {@code spotbugsMain}'s XML report, which doesn't exist when there was nothing to analyse.
   *
   * @return the XML report
   */
  @Internal
  public abstract RegularFileProperty getXmlReport();

  /**
   * Main's class directories, to tell a module without classes from a report that's missing.
   *
   * @return the class directories
   */
  @Internal
  public abstract ConfigurableFileCollection getClassDirectories();

  /**
   * Main's source directories, to turn a finding's package-relative source path into a file.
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
   * The module's findings file, which the output names.
   *
   * @return the findings file
   */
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
    String ref = getNewCodeFrom().get();
    // Before the report, so a wrong reference fails in a module without classes too.
    ChangedLines.Result changed =
        ChangedLines.since(
            getProjectDirectory().get().getAsFile(),
            ref,
            "sterling.spotbugs.newCodeFrom",
            ChangedLines.JVM);
    List<File> sources = List.copyOf(getSourceDirectories().getFiles());
    List<Element> bugs = bugs();
    SpotbugsNewCode newCode = new SpotbugsNewCode(changed, sources);
    List<Element> fresh = bugs.stream().filter(newCode::isNew).toList();

    File root = getRootDirectory().get().getAsFile();
    String file = SourcePaths.relative(root.toPath(), getFindingsFile().get().getAsFile());
    String summary =
        NewCodeReport.summary(
            ref, changed.mergeBase(), fresh.size(), bugs.size() - fresh.size(), file);
    if (fresh.isEmpty()) {
      getLogger().lifecycle(summary);
      return;
    }
    Function<String, String> path = SourcePaths.resolver(root, sources);
    NewCodeReport.lines(
            fresh.stream().map(bug -> SpotbugsSummaryTask.line(bug, path)).toList(), file)
        .forEach(getLogger()::error);
    getLogger().error(summary);
    ProblemReports.report(
        getObjects(), getLogger(), SpotbugsSummaryTask.findings(fresh, path, root));
    if (!getIgnoreFailures().get()) {
      throw new GradleException(NewCodeReport.failure(ref, fresh.size()));
    }
  }

  private List<Element> bugs() {
    File report = getXmlReport().get().getAsFile();
    if (report.isFile()) {
      return Xml.children(Xml.parseReport(report, "SpotBugs").getDocumentElement(), "BugInstance");
    }
    if (SpotbugsReport.hasClasses(getClassDirectories()) && !getIgnoreFailures().get()) {
      throw new GradleException(
          "There is no SpotBugs report, so its findings on new code aren't known. Run spotbugsMain"
              + " in the same build, with its XML report on.");
    }
    return List.of();
  }
}
