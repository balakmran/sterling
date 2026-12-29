package dev.balakmran.sterling.internal;

import java.io.File;
import java.util.List;
import java.util.stream.Collectors;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.Provider;
import org.w3c.dom.Element;

/**
 * Keeps {@code spotbugsMain} failing when SpotBugs itself fails, while {@code spotbugs.newCodeFrom}
 * is set.
 *
 * <p>Findings must not fail the task then, so its {@code ignoreFailures} is on, which makes the
 * SpotBugs plugin ignore a crash and a report it couldn't write too. These actions delete the last
 * run's reports first, so they can't pass for this run's, and then check that each was written and
 * that SpotBugs met no errors.
 */
public final class SpotbugsReport {
  private SpotbugsReport() {}

  /**
   * The action that deletes the last run's reports.
   *
   * @param checked whether to: only while Sterling itself has the failures ignored
   * @param reports the reports the task has to write
   * @return the action, for {@code doFirst}
   */
  public static Action<Task> delete(Provider<Boolean> checked, Provider<List<File>> reports) {
    return new Delete(checked, reports);
  }

  /**
   * The action that checks the reports.
   *
   * @param checked whether to check: only while Sterling itself has the failures ignored
   * @param xml the XML report
   * @param reports the reports the task has to write
   * @param classes the analysed class directories
   * @return the action, for {@code doLast}
   */
  public static Action<Task> verify(
      Provider<Boolean> checked,
      Provider<File> xml,
      Provider<List<File>> reports,
      FileCollection classes) {
    return new Verify(checked, xml, reports, classes);
  }

  /**
   * Whether there's a class to analyse.
   *
   * @param directories the class directories
   * @return true when one holds a class file
   */
  static boolean hasClasses(FileCollection directories) {
    return directories.getAsFileTree().getFiles().stream()
        .anyMatch(file -> file.getName().endsWith(".class"));
  }

  /**
   * How many errors SpotBugs met while it analysed. It then exits as failed, but writes the report.
   *
   * @param bugCollection the report's {@code <BugCollection>} element
   * @return the count, not including classes it couldn't find, which it only warns about
   */
  static int errors(Element bugCollection) {
    List<Element> errors = Xml.children(bugCollection, "Errors");
    return errors.isEmpty()
        ? 0
        : SpotbugsSummaryTask.parseLine(errors.get(0).getAttribute("errors"));
  }

  private static final class Delete implements Action<Task> {
    private final Provider<Boolean> checked;
    private final Provider<List<File>> reports;

    Delete(Provider<Boolean> checked, Provider<List<File>> reports) {
      this.checked = checked;
      this.reports = reports;
    }

    @Override
    public void execute(Task task) {
      if (!checked.get()) {
        return;
      }
      for (File report : reports.get()) {
        if (report.isFile() && !report.delete()) {
          throw new GradleException("Couldn't delete the last SpotBugs report, " + report + ".");
        }
      }
    }
  }

  private static final class Verify implements Action<Task> {
    private final Provider<Boolean> checked;
    private final Provider<File> xml;
    private final Provider<List<File>> reports;
    private final FileCollection classes;

    Verify(
        Provider<Boolean> checked,
        Provider<File> xml,
        Provider<List<File>> reports,
        FileCollection classes) {
      this.checked = checked;
      this.xml = xml;
      this.reports = reports;
      this.classes = classes;
    }

    @Override
    public void execute(Task task) {
      if (!checked.get()) {
        return;
      }
      List<File> required = reports.get();
      // One it couldn't finish is left empty.
      List<File> missing = required.stream().filter(report -> report.length() == 0).toList();
      if (!missing.isEmpty()) {
        if (hasClasses(classes)) {
          throw new GradleException(
              missing.size() == required.size()
                  ? "SpotBugs failed before it wrote a report. See its output."
                  : "SpotBugs couldn't write "
                      + missing.stream().map(File::toString).collect(Collectors.joining(", "))
                      + ". See its output.");
        }
        return;
      }
      File file = xml.get();
      if (!file.isFile()) {
        return;
      }
      int errors = errors(Xml.parseReport(file, "SpotBugs").getDocumentElement());
      if (errors > 0) {
        throw new GradleException(
            "SpotBugs couldn't finish its analysis: "
                + errors
                + (errors == 1 ? " error" : " errors")
                + ", in "
                + file
                + ".");
      }
    }
  }
}
