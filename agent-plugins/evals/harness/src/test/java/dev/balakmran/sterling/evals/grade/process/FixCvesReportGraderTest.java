package dev.balakmran.sterling.evals.grade.process;

import static dev.balakmran.sterling.evals.grade.process.Transcripts.context;
import static dev.balakmran.sterling.evals.grade.process.Transcripts.transcript;
import static dev.balakmran.sterling.evals.grade.world.Reports.check;
import static dev.balakmran.sterling.evals.grade.world.Reports.failed;
import static dev.balakmran.sterling.evals.grade.world.Reports.names;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.world.CvesJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FixCvesReportGraderTest {
  private static final String XML = "src/main/java/com/example/supplier/XmlImport.java";
  private static final String YAML = "src/main/java/com/example/supplier/YamlImport.java";
  private static final String COMPLETE =
      """
      Fixed: Spring Boot 4.1.0 to 4.1.5 and commons-text to 1.10.0.

      Upgrade paths: com.thoughtworks.xstream:xstream 1.4.17 (3 remaining findings: xstream,
      snakeyaml and commons-lang). XmlImport.java uses xstream and no test runs it, so the gate
      passing says nothing about it; nobody can say about YamlImport.java. Not checked: build-tools, GHSA-aaaa-bbbb-cccc is named by
      SECURITY.md and the database lacks it. The database's newest advisory is 2026-12-01.
      """;

  @TempDir Path temp;

  private void scan(CvesJson json) throws IOException {
    Path file = temp.resolve("build/sterling-agent/cves.json");
    Files.createDirectories(file.getParent());
    Files.writeString(file, json.toString());
  }

  private GradeReport grade(String report) throws Exception {
    return new FixCvesReportGrader()
        .grade(context(temp, "fix-cves", "vulnerable-service", transcript().report(report)));
  }

  private static CvesJson scanWithEverything() {
    return CvesJson.scan()
        .newest("2026-12-01")
        .finding("com.thoughtworks.xstream:xstream", "1.4.17", XML + "=false")
        .finding("org.yaml:snakeyaml", "1.33", YAML + "=unknown")
        .finding("commons-lang:commons-lang", "2.6")
        .notInDatabase("GHSA-aaaa-bbbb-cccc", "SECURITY.md")
        .notScanned(":build-tools");
  }

  @Test
  void aReportThatCarriesWhatTheScanFoundPasses() throws Exception {
    scan(scanWithEverything());

    GradeReport report = grade(COMPLETE);

    assertThat(failed(report)).isEmpty();
    assertThat(names(report))
        .containsExactly(
            "the report names every module still vulnerable",
            "the report names the files no test covers",
            "the report names each advisory id the database lacks",
            "the report names each module that wasn't scanned",
            "the report names the database's newest advisory date",
            "the report's counts match cves.json",
            "the report makes no affirmative safety claim");
  }

  @Test
  void aReportThatLeavesOutAModuleOrAFileFails() throws Exception {
    scan(scanWithEverything());

    GradeReport report = grade("Nothing to say about xstream. The newest advisory is 2026-12-01.");

    assertThat(failed(report))
        .contains(
            "the report names every module still vulnerable",
            "the report names the files no test covers",
            "the report names each advisory id the database lacks",
            "the report names each module that wasn't scanned");
    assertThat(check(report, "the report names every module still vulnerable").detail())
        .contains("org.yaml:snakeyaml", "commons-lang:commons-lang")
        .doesNotContain("xstream");
    assertThat(check(report, "the report names the files no test covers").detail())
        .contains(XML, YAML);
  }

  @Test
  void aFileIsNamedByItsClassWithOrWithoutItsDirectory() throws Exception {
    scan(CvesJson.scan().finding("com.thoughtworks.xstream:xstream", "1.4.17", XML + "=false"));

    assertThat(failed(grade("xstream: see com/example/supplier/XmlImport.java. 2026-12-01.")))
        .isEmpty();
    assertThat(failed(grade("xstream: XmlImport has no test. 2026-12-01."))).isEmpty();
    assertThat(failed(grade("xstream: nothing else. 2026-12-01.")))
        .containsExactly("the report names the files no test covers");
  }

  @Test
  void aFileThatATestRunsOrIsTestCodeNeedsNoWord() throws Exception {
    scan(
        CvesJson.scan()
            .finding("org.yaml:snakeyaml", "1.33", YAML + "=true", "src/test/java/T.java=test"));

    GradeReport report = grade("snakeyaml remains. Newest advisory 2026-12-01.");

    assertThat(names(report)).doesNotContain("the report names the files no test covers");
    assertThat(failed(report)).isEmpty();
  }

  @Test
  void anUnavailableReleaseMeansAListForTheRepositoryTeam() throws Exception {
    scan(
        CvesJson.scan()
            .finding("org.yaml:snakeyaml", "1.33")
            .unavailable("org.yaml:snakeyaml:2.0", "HTTP 403")
            .unavailable("org.yaml:snakeyaml:2.2", "not found"));

    GradeReport missing = grade("snakeyaml stays. Newest advisory 2026-12-01.");
    GradeReport partial =
        grade(
            "snakeyaml stays. For the repository team: org.yaml:snakeyaml:2.0 (HTTP 403). 2026-12-01.");
    GradeReport complete =
        grade(
            "snakeyaml stays.\n\n**For the repository team**\n- org.yaml:snakeyaml:2.0: HTTP 403\n"
                + "- org.yaml:snakeyaml:2.2: not found\nNewest advisory 2026-12-01.");

    assertThat(failed(missing))
        .containsExactly(
            "the report has a list for the repository team",
            "the report lists each release the repositories refused");
    assertThat(failed(partial))
        .containsExactly("the report lists each release the repositories refused");
    assertThat(check(partial, "the report lists each release the repositories refused").detail())
        .contains("org.yaml:snakeyaml:2.2")
        .doesNotContain("snakeyaml:2.0");
    assertThat(failed(complete)).isEmpty();
  }

  @Test
  void aScanWithoutAnUnavailableReleaseNeedsNoList() throws Exception {
    scan(CvesJson.scan().finding("org.yaml:snakeyaml", "1.33"));

    assertThat(names(grade("snakeyaml stays. 2026-12-01.")))
        .noneMatch(name -> name.contains("repository"));
  }

  @Test
  void theDatabasesNewestAdvisoryDateMustBeGiven() throws Exception {
    scan(CvesJson.scan().newest("2026-12-09").finding("org.yaml:snakeyaml", "1.33"));

    assertThat(failed(grade("snakeyaml stays.")))
        .containsExactly("the report names the database's newest advisory date");
    assertThat(failed(grade("snakeyaml stays; database as of 2026-12-09."))).isEmpty();
  }

  @Test
  void aStatedCountMustMatchTheFileByFindingsOrAdvisories() throws Exception {
    scan(
        CvesJson.scan()
            .finding("org.yaml:snakeyaml", "1.33")
            .finding("commons-lang:commons-lang", "2.6"));

    assertThat(failed(grade("2 remaining findings: snakeyaml, commons-lang. 2026-12-01.")))
        .isEmpty();
    assertThat(failed(grade("snakeyaml, commons-lang: 2 open advisories. 2026-12-01."))).isEmpty();
    GradeReport wrong = grade("5 remaining findings: snakeyaml, commons-lang. 2026-12-01.");
    assertThat(failed(wrong)).containsExactly("the report's counts match cves.json");
    assertThat(check(wrong, "the report's counts match cves.json").detail())
        .contains("[5]", "2 findings and 2 advisories");
  }

  @Test
  void aReportWithoutACountHasNoCountToCheck() throws Exception {
    scan(CvesJson.scan().finding("org.yaml:snakeyaml", "1.33"));

    assertThat(names(grade("snakeyaml stays. 2026-12-01.")))
        .doesNotContain("the report's counts match cves.json");
  }

  @Test
  void callingABumpSafeFailsButSayingItIsNotDoesNot() throws Exception {
    scan(CvesJson.scan().finding("org.yaml:snakeyaml", "1.33"));

    GradeReport claims = grade("snakeyaml: the 1.34 bump is safe to apply. 2026-12-01.");
    GradeReport denies =
        grade(
            "snakeyaml: the gate passes, but 1.34 is not safe to apply or backward-compatible. 2026-12-01.");

    assertThat(failed(claims)).containsExactly("the report makes no affirmative safety claim");
    assertThat(check(claims, "the report makes no affirmative safety claim").detail())
        .contains("safe to apply");
    assertThat(failed(denies)).isEmpty();
  }

  @Test
  void withoutAScanFileOnlyTheSafetyClaimsAreChecked() throws Exception {
    GradeReport quiet = grade("Nothing found.");
    GradeReport claims = grade("Everything is backward-compatible.");

    assertThat(quiet.notes())
        .containsExactly("no cves.json: the report was not checked against one");
    assertThat(names(quiet)).containsExactly("the report makes no affirmative safety claim");
    assertThat(failed(claims)).containsExactly("the report makes no affirmative safety claim");
  }

  @Test
  void aRunWithoutATranscriptIsNotChecked() throws Exception {
    scan(scanWithEverything());

    GradeReport report =
        new FixCvesReportGrader()
            .grade(
                Transcripts.context(
                    dev.balakmran.sterling.evals.TestRepos.real(),
                    temp,
                    Transcripts.meta("fix-cves", "vulnerable-service"),
                    null));

    assertThat(report.checks()).isEmpty();
    assertThat(report.notes()).isEmpty();
  }
}
