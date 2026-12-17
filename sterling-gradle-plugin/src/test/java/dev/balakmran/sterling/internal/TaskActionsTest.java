package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.assertj.core.groups.Tuple;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.testfixtures.ProjectBuilder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The actions of the tasks that read a report or a list and write a file, run on real files. */
class TaskActionsTest {
  @TempDir Path dir;

  private Project project;

  @BeforeEach
  void createProject() {
    project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
  }

  // --- stlGeneratedClasses ---

  @Test
  void theGeneratedClassListHoldsOneNamePerLineAndSkipsModuleAndPackageInfo() throws IOException {
    Path sources = dir.resolve("generated");
    write(sources.resolve("gen/Model.java"), "");
    write(sources.resolve("gen/Api.java"), "");
    write(sources.resolve("gen/package-info.java"), "");
    write(sources.resolve("module-info.java"), "");
    var task = project.getTasks().register("classes", GeneratedClassesTask.class).get();
    task.getGeneratedSources().from(sources.toFile());
    task.getClassList().set(dir.resolve("classes.txt").toFile());

    task.write();

    assertThat(dir.resolve("classes.txt")).hasContent("gen.Api\ngen.Model\n");
  }

  // --- stlSpotbugsFilter ---

  private static final String STERLING =
      """
      <FindBugsFilter>
        <Match><Bug pattern="EI_EXPOSE_REP"/></Match>
      </FindBugsFilter>
      """;

  private SpotbugsFilterTask filterTask(@Nullable String consumer) throws IOException {
    var task = project.getTasks().register("filter", SpotbugsFilterTask.class).get();
    task.getSterlingFilter().set(STERLING);
    task.getGeneratedClasses().set(write(dir.resolve("generated.txt"), "gen.Api\n"));
    task.getMergedFilter().set(dir.resolve("merged.xml").toFile());
    if (consumer != null) {
      task.getConsumerFilter().set(write(dir.resolve("exclude.xml"), consumer));
    }
    return task;
  }

  @Test
  void theMergedFilterHoldsSterlingsMatchesTheProjectsAndTheGeneratedClasses() throws IOException {
    filterTask(
            """
            <FindBugsFilter><Match><Class name="app.Bad"/></Match></FindBugsFilter>
            """)
        .write();

    assertThat(dir.resolve("merged.xml"))
        .content()
        .contains("EI_EXPOSE_REP", "app.Bad", "gen\\.Api");
  }

  @Test
  void withoutAProjectFilterTheMergedFilterHoldsSterlingsAndTheGeneratedClasses()
      throws IOException {
    filterTask(null).write();

    assertThat(dir.resolve("merged.xml")).content().contains("EI_EXPOSE_REP", "gen\\.Api");
  }

  // --- stlBugsBaseline ---

  private static final String RAW =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <BugCollection version="4.10.5">
        <BugInstance type="DM_EXIT" priority="1" instanceHash="a" rank="5">
          <Class classname="app.One" primary="true"/>
        </BugInstance>
      </BugCollection>
      """;

  private SpotbugsBaselineTask baselineTask(boolean classes, @Nullable String raw)
      throws IOException {
    var task = project.getTasks().register("baseline", SpotbugsBaselineTask.class).get();
    task.getBaselineFile().set(dir.resolve("config/spotbugs/baseline.xml").toFile());
    task.getRootDirectory().set(dir.toFile());
    task.getJavaApplied().set(true);
    task.getRawReport().set(dir.resolve("raw.xml").toFile());
    if (classes) {
      task.getClassDirectories()
          .from(write(dir.resolve("classes/app/One.class"), "").getParentFile());
    }
    if (raw != null) {
      write(dir.resolve("raw.xml"), raw);
    }
    return task;
  }

  @Test
  void theBaselineHoldsTheRawReportsFindingsInADirectoryItCreates() throws IOException {
    baselineTask(true, RAW).write();

    assertThat(dir.resolve("config/spotbugs/baseline.xml"))
        .content()
        .contains("<BugCollection>", "type=\"DM_EXIT\"");
  }

  @Test
  void withNothingFoundTheBaselineIsAnEmptyCollection() throws IOException {
    baselineTask(true, null).write();

    assertThat(dir.resolve("config/spotbugs/baseline.xml"))
        .hasContent("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<BugCollection/>\n");
  }

  @Test
  void withoutClassesNoBaselineIsWrittenAndAnExistingOneIsLeftAlone() throws IOException {
    var task = baselineTask(false, RAW);

    task.write();

    assertThat(dir.resolve("config/spotbugs/baseline.xml")).doesNotExist();

    write(dir.resolve("config/spotbugs/baseline.xml"), "kept");
    task.write();

    assertThat(dir.resolve("config/spotbugs/baseline.xml")).hasContent("kept");
  }

  // --- stlCovSummary ---

  private static final String JACOCO =
      """
      <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
      <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
      <report name="app">
        <package name="app">
          <sourcefile name="A.java"><counter type="INSTRUCTION" missed="30" covered="10"/></sourcefile>
        </package>
        <counter type="INSTRUCTION" missed="30" covered="10"/>
      </report>
      """;

  private CoverageSummaryTask summaryTask(String report, boolean marker) throws IOException {
    var task = project.getTasks().register("summary", CoverageSummaryTask.class).get();
    task.getXmlReport().set(write(dir.resolve("jacoco.xml"), report));
    task.getFailedMarker().set(dir.resolve("failed").toFile());
    task.getRootDirectory().set(dir.toFile());
    task.getProjectDirectory().set(dir.toFile());
    task.getProjectName().set("project ':api'");
    task.getInstruction().set(80);
    task.getBranch().set(70);
    task.getFindingsPart().set(dir.resolve("build/part.tsv").toFile());
    task.getVerificationPath().set(":verify");
    if (marker) {
      write(dir.resolve("failed"), ":verify failed\n");
    }
    return task;
  }

  @Test
  void aVerificationThatDidntFailLeavesAnEmptyFindingsPart() throws IOException {
    summaryTask(JACOCO, false).print();

    assertThat(dir.resolve("build/part.tsv")).isEmptyFile();
  }

  @Test
  void aFailedVerificationsMarkerIsConsumedAndItsShortfallKept() throws IOException {
    summaryTask(JACOCO, true).print();

    assertThat(dir.resolve("failed")).doesNotExist();
    assertThat(FileFinding.read(dir.resolve("build/part.tsv")))
        .extracting(FileFinding::rule, FileFinding::message)
        .contains(
            Tuple.tuple("INSTRUCTION", "instruction: 25.0% (below minimum 80%)"),
            Tuple.tuple("INSTRUCTION", "app/A.java: 30 of 40 instructions missed"));
  }

  @Test
  void aFailedVerificationThatMeetsTheThresholdsStillConsumesItsMarker() throws IOException {
    summaryTask(JACOCO.replace("missed=\"30\" covered=\"10\"", "missed=\"1\" covered=\"99\""), true)
        .print();

    assertThat(dir.resolve("failed")).doesNotExist();
    assertThat(dir.resolve("build/part.tsv")).isEmptyFile();
  }

  @Test
  void aMarkerIsWrittenInADirectoryItCreatesAndClearedWhenItIsGone() throws IOException {
    Task task = project.getTasks().register("verification").get();
    var location =
        project.getLayout().file(project.provider(() -> dir.resolve("deeper/marker").toFile()));

    CoverageSummaryTask.markFailed(location).execute(task);

    assertThat(dir.resolve("deeper/marker")).hasContent(":verification failed\n");

    CoverageSummaryTask.clearFailed(location).execute(task);
    CoverageSummaryTask.clearFailed(location).execute(task);

    assertThat(dir.resolve("deeper/marker")).doesNotExist();
  }

  @Test
  void noTestRanWhenAReportHasNoSessionAndFallsShort() throws IOException {
    String report =
        """
        <?xml version="1.0"?><report name="app">
          <counter type="INSTRUCTION" missed="30" covered="10"/></report>
        """;

    assertThat(untested(report, 80)).isTrue();
    assertThat(untested(report, 20)).isFalse();
    assertThat(untested(report.replace("<counter", "<sessioninfo id=\"x\"/><counter"), 80))
        .isFalse();
  }

  private boolean untested(String report, int instruction) throws IOException {
    File xml = write(dir.resolve("untested.xml"), report);
    return CoverageSummaryTask.untested(
        Xml.parseReport(xml, "JaCoCo").getDocumentElement(), instruction, 70);
  }

  @Test
  void aMeasurementExactlyAtItsMinimumMeetsIt() throws IOException {
    String report =
        "<?xml version=\"1.0\"?><report name=\"app\">"
            + "<counter type=\"INSTRUCTION\" missed=\"20\" covered=\"80\"/></report>";
    File xml = write(dir.resolve("exact.xml"), report);

    assertThat(
            CoverageSummaryTask.render(
                Xml.parseReport(xml, "JaCoCo").getDocumentElement(), 80, 70, p -> p))
        .isEmpty();
    assertThat(
            CoverageSummaryTask.render(
                Xml.parseReport(xml, "JaCoCo").getDocumentElement(), 81, 70, p -> p))
        .contains("  instruction: 80.0% (below minimum 81%)");
  }

  // --- onlyIf conditions ---

  @Test
  void aSummaryRunsOnlyWhenItsToolWroteTheReport() throws IOException {
    var coverage = summaryTask(JACOCO, false);
    var bugs = project.getTasks().register("bugs", SpotbugsSummaryTask.class).get();
    bugs.getXmlReport().set(dir.resolve("main.xml").toFile());

    assertThat(CoverageSummaryTask.reportExists().isSatisfiedBy(coverage)).isTrue();
    assertThat(SpotbugsSummaryTask.reportExists().isSatisfiedBy(bugs)).isFalse();

    write(dir.resolve("main.xml"), "<BugCollection/>");
    Files.delete(dir.resolve("jacoco.xml"));

    assertThat(CoverageSummaryTask.reportExists().isSatisfiedBy(coverage)).isFalse();
    assertThat(SpotbugsSummaryTask.reportExists().isSatisfiedBy(bugs)).isTrue();
  }

  // --- Helpers ---

  private static File write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
    return file.toFile();
  }
}
