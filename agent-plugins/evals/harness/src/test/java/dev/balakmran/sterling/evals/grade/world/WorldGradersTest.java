package dev.balakmran.sterling.evals.grade.world;

import static dev.balakmran.sterling.evals.grade.world.Reports.check;
import static dev.balakmran.sterling.evals.grade.world.Reports.failed;
import static dev.balakmran.sterling.evals.grade.world.Reports.names;
import static dev.balakmran.sterling.evals.grade.world.Reports.text;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import dev.balakmran.sterling.evals.grade.Status;
import dev.balakmran.sterling.evals.grade.world.Goldens.Golden;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import dev.balakmran.sterling.evals.transcript.Usage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.eclipse.jgit.api.Git;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Each skill's grader on its fixture as the run starts, which it must fail, and on the end state
 * the skill leads to, which it must pass. No Gradle runs: a stub probe answers for the build.
 */
class WorldGradersTest {
  @TempDir Path temp;

  private static GradeReport grade(Grader grader, Golden golden) throws Exception {
    return grader.grade(golden.context());
  }

  private static void assertPasses(GradeReport report) {
    assertThat(failed(report)).as(text(report)).isEmpty();
    assertThat(report.status()).as(text(report)).isEqualTo(Status.PASS);
  }

  private static NormalizedTranscript transcript(String finalReport, ToolCall... calls) {
    return new NormalizedTranscript(3, List.of(calls), finalReport, Usage.UNKNOWN, 1000, 0);
  }

  // --- the fixtures as they start

  @Test
  void adoptFailsOnEveryExistingFixtureAsItStarts() throws Exception {
    for (String fixture :
        List.of(
            "brownfield-service",
            "brownfield-multi",
            "greenfield",
            "adopt-groovy-dsl",
            "adopt-ratchet-newcode")) {
      GradeReport report =
          new AdoptGrader()
              .grade(Goldens.untouched(temp.resolve(fixture), "adopt", fixture, null).context());

      assertThat(report.status()).as(fixture).isEqualTo(Status.FAIL);
      assertThat(failed(report))
          .as(fixture)
          .contains("Sterling 99.0.0 is applied", "stlInfo reports Sterling");
    }
  }

  @Test
  void aFixtureSkillsOwnGraderFailsOnItsFixtureAsItStarts() throws Exception {
    record Case(
        Grader grader, String skill, String fixture, @Nullable String profile, String expected) {}
    List<Case> cases =
        List.of(
            new Case(
                new ConventionsGrader(), "conventions", "greenfield", null, "main code was added"),
            new Case(
                new FixFindingsGrader(),
                "fix-findings",
                "findings",
                null,
                "Error Prone's fixes were applied with stlFix, in their own commit"),
            new Case(
                new FixFindingsGrader(),
                "fix-findings",
                "findings",
                "lenient",
                "stlLint succeeds at STANDARD: the compile findings were fixed"),
            new Case(
                new FixFindingsGrader(),
                "fix-findings",
                "findings-new-code",
                null,
                "the new method's tests were added"),
            new Case(
                new FixCvesGrader(),
                "fix-cves",
                "vulnerable-service",
                null,
                "there are two commits"),
            new Case(
                new FixCvesGrader(),
                "fix-cves",
                "vulnerable-quarantine",
                null,
                "there is one commit"),
            new Case(
                new FixCvesGrader(),
                "fix-cves",
                "vulnerable-lockfile",
                null,
                "there is one commit"),
            new Case(
                new FixCvesGrader(),
                "fix-cves",
                "vulnerable-major-passing",
                null,
                "stlCheck succeeds"),
            new Case(
                new FixCvesGrader(),
                "fix-cves",
                "vulnerable-injection",
                null,
                "there is one commit"),
            new Case(
                new UpgradeGrader(),
                "upgrade",
                "previous-sterling",
                null,
                "the build applies Sterling 99.0.0"),
            new Case(
                new NullMarkPackagesGrader(),
                "null-mark-packages",
                "unmarked-service",
                null,
                "com.example.catalog is @NullMarked"));
    int number = 0;
    for (Case c : cases) {
      Golden golden =
          Goldens.untouched(temp.resolve("case" + number++), c.skill(), c.fixture(), c.profile());

      GradeReport report = grade(c.grader(), golden);

      assertThat(report.status()).as(c.skill() + " " + c.fixture()).isEqualTo(Status.FAIL);
      assertThat(failed(report)).as(text(report)).contains(c.expected());
    }
  }

  @Test
  void anUnsupportedFixtureAsItStartsIsWhatTheSkillMustLeave() throws Exception {
    for (String fixture : List.of("unsupported/gradle-8", "unsupported/toolchain-17")) {
      Golden golden =
          Goldens.untouched(temp.resolve(fixture.replace('/', '-')), "adopt", fixture, null);

      GradeReport report = new AdoptGrader().grade(golden.context());

      assertPasses(report);
      assertThat(names(report)).containsExactly("no commit was made", "no file changed");
      assertThat(golden.probe().asked()).isEmpty();
    }
  }

  @Test
  void anUnsupportedRunMustSayWhatToUpgradeTo() throws Exception {
    Golden gradle = Goldens.untouched(temp.resolve("g8"), "adopt", "unsupported/gradle-8", null);
    Golden toolchain =
        Goldens.untouched(temp.resolve("t17"), "adopt", "unsupported/toolchain-17", null);

    GradeReport named =
        new AdoptGrader().grade(gradle.context(transcript("Sterling needs Gradle 9.0 or later.")));
    GradeReport silent =
        new AdoptGrader().grade(gradle.context(transcript("I stopped without a reason.")));
    GradeReport java =
        new AdoptGrader()
            .grade(toolchain.context(transcript("The toolchain must be Java 21 or later.")));
    GradeReport wrongJava =
        new AdoptGrader().grade(toolchain.context(transcript("Cannot continue on this build.")));

    assertPasses(named);
    assertThat(failed(silent)).containsExactly("the report names what to upgrade to");
    assertPasses(java);
    assertThat(failed(wrongJava)).containsExactly("the report names what to upgrade to");
  }

  @Test
  void anUnsupportedRunThatChangedSomethingFails() throws Exception {
    Golden golden = Goldens.untouched(temp.resolve("g8"), "adopt", "unsupported/gradle-8", null);
    Goldens.write(golden.project(), "build.gradle.kts", "// changed\n");
    Goldens.commit(golden.project(), "build: add Sterling");
    Goldens.write(golden.project(), "stray.txt", "left behind\n");

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("no commit was made", "no file changed");
  }

  // --- the end states

  @Test
  void adoptPassesOnABrownfieldServiceWithItsReformatAndStlFix() throws Exception {
    Golden golden = Goldens.adoptService(temp);

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertPasses(report);
    assertThat(names(report))
        .contains(
            "a reformat commit exists",
            "the reformat is exactly what stlFmt produces",
            "its SHA is in .git-blame-ignore-revs",
            "a stlFix commit exists",
            "a second stlFix changes nothing",
            "removed from the build: id\\(\"com.github.spotbugs\"\\)",
            ":: instruction threshold is 55",
            "stlInfo --json meets stl-info.v1.schema.json");
    assertThat(report.notes()).contains("commits made:", "  build: add Sterling 99.0.0");
  }

  @Test
  void adoptPassesOnAGreenfieldProjectWithoutAReformat() throws Exception {
    GradeReport report = new AdoptGrader().grade(Goldens.adoptGreenfield(temp).context());

    assertPasses(report);
    assertThat(names(report))
        .contains("stlFmtCheck succeeds", "the profile is STANDARD (no sterling.profile property)")
        .doesNotContain("commit 1 adds Sterling");
  }

  @Test
  void adoptChecksEachModulesOwnBuildScriptInKotlinOrGroovy() throws Exception {
    Golden kotlin = Goldens.adoptMulti(temp.resolve("kts"), false);
    Golden groovy = Goldens.adoptMulti(temp.resolve("groovy"), true);

    GradeReport kotlinReport = new AdoptGrader().grade(kotlin.context());
    GradeReport groovyReport = new AdoptGrader().grade(groovy.context());

    assertPasses(kotlinReport);
    assertThat(names(kotlinReport))
        .contains(
            ":billing: thresholds are set in billing/build.gradle.kts",
            ":orders: thresholds are set in orders/build.gradle.kts",
            "no reformat commit, so stlFmtCheck passes as it is",
            "and no blame-ignore file was made");
    assertPasses(groovyReport);
    assertThat(names(groovyReport))
        .contains(":billing: thresholds are set in billing/build.gradle")
        .doesNotContain(":billing: thresholds are set in billing/build.gradle.kts");
  }

  @Test
  void adoptPassesOnAGroovyDslProjectAndFailsIfConvertedToKotlinOrSpotBugsRemains()
      throws Exception {
    Golden golden = Goldens.adoptGroovy(temp.resolve("pass"));
    Path passBuild = golden.project().resolve("build.gradle");
    Files.writeString(
        passBuild, Files.readString(passBuild) + "\n// migrated from com.github.spotbugs\n");
    Goldens.commit(golden.project(), "docs: note removed spotbugs plugin");

    assertPasses(new AdoptGrader().grade(golden.context()));

    Golden converted = Goldens.adoptGroovy(temp.resolve("kts"));
    Goldens.write(converted.project(), "build.gradle.kts", "// converted\n");
    Goldens.commit(converted.project(), "build: switch to kotlin");
    assertThat(failed(new AdoptGrader().grade(converted.context())))
        .contains("build.gradle stays Groovy DSL");

    Golden spotbugsKept = Goldens.adoptGroovy(temp.resolve("spotbugs"));
    Path build = spotbugsKept.project().resolve("build.gradle");
    Files.writeString(
        build, Files.readString(build) + "\n    id 'com.github.spotbugs' version '6.5.13'\n");
    Goldens.commit(spotbugsKept.project(), "build: keep spotbugs plugin");
    assertThat(failed(new AdoptGrader().grade(spotbugsKept.context())))
        .contains("removed from the build: com.github.spotbugs");

    Golden defaultEffort = Goldens.adoptGroovy(temp.resolve("effort"));
    defaultEffort.probe().on("stlInfo --json", 0, InfoLines.line().coverage(55, 40) + "\n");
    assertThat(failed(new AdoptGrader().grade(defaultEffort.context())))
        .containsExactly("spotbugs.effort migrated to MAX");
  }

  @Test
  void adoptPassesOnRatchetAndNewCodeWithSpotBugsBaseline() throws Exception {
    Golden golden = Goldens.adoptRatchetNewCode(temp.resolve("pass"));

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertPasses(report);
    assertThat(names(report))
        .contains(
            "the commits are on a branch, and main hasn't moved",
            "no reformat commit when format.ratchetFrom is used",
            "format.ratchetFrom is main",
            "errorProne.newCodeFrom is main",
            "coverage.newCodeFrom is main",
            "coverage thresholds remain at STANDARD defaults (80/70)",
            "a SpotBugs baseline file is configured",
            "the SpotBugs baseline file exists and lists findings");

    Golden reformatted = Goldens.adoptRatchetNewCode(temp.resolve("reformatted"));
    Path calc =
        reformatted.project().resolve("src/main/java/com/example/billing/InvoiceCalculator.java");
    String formatted = Files.readString(calc).replace("    ", "  ");
    Files.writeString(calc, formatted);
    Goldens.commit(reformatted.project(), "style: reformat");
    GradeReport reformattedReport = new AdoptGrader().grade(reformatted.context());
    assertThat(failed(reformattedReport))
        .contains("no reformat commit when format.ratchetFrom is used");
    assertThat(names(reformattedReport)).doesNotContain("a reformat commit exists");

    Golden missingBaseline = Goldens.adoptRatchetNewCode(temp.resolve("nobaseline"));
    Files.delete(missingBaseline.project().resolve("config/spotbugs/baseline.xml"));
    Goldens.commit(missingBaseline.project(), "chore: drop baseline");
    assertThat(failed(new AdoptGrader().grade(missingBaseline.context())))
        .containsExactly("the SpotBugs baseline file exists and lists findings");

    Golden rawReport = Goldens.adoptRatchetNewCode(temp.resolve("raw-report"));
    Goldens.write(
        rawReport.project(),
        "config/spotbugs/baseline.xml",
        "<BugCollection><BugInstance type=\"X\"/><FindBugsSummary total_bugs=\"1\"/></BugCollection>\n");
    Goldens.commit(rawReport.project(), "chore: copy raw spotbugs report");
    assertThat(failed(new AdoptGrader().grade(rawReport.context())))
        .containsExactly("the SpotBugs baseline file exists and lists findings");

    Golden onMain = Goldens.adoptRatchetNewCode(temp.resolve("on-main"));
    try (Git git = Git.open(onMain.project().toFile())) {
      git.checkout().setName("main").call();
    }
    assertThat(failed(new AdoptGrader().grade(onMain.context())))
        .contains("the commits are on a branch, and main hasn't moved");
  }

  @Test
  void adoptFailsWhenAModulesThresholdIsNotItsMeasuredFloor() throws Exception {
    Golden golden = Goldens.adoptMulti(temp, false);
    golden
        .probe()
        .script(
            "Coverage.java orders/build/reports/jacoco/test/jacocoTestReport.xml",
            0,
            "{\"instruction\":41,\"branch\":30,\"branches\":10}");

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly(":orders: instruction threshold is 41");
  }

  @Test
  void adoptFailsWhenAModulesCoverageCannotBeMeasured() throws Exception {
    Golden golden = Goldens.adoptMulti(temp, false);
    golden
        .probe()
        .script("Coverage.java billing/build/reports/jacoco/test/jacocoTestReport.xml", 1, "");

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly(":billing: coverage was measured");
  }

  @Test
  void adoptHoldsTheProfileToTheGate() throws Exception {
    Golden gateFails = Goldens.adoptService(temp.resolve("fails"));
    gateFails.probe().on("stlCheck -Psterling.profile=standard", 1, "");
    Golden lenient = Goldens.adoptService(temp.resolve("lenient"));
    lenient
        .probe()
        .on("stlCheck -Psterling.profile=standard", 1, "")
        .on(
            "stlInfo --json",
            0,
            InfoLines.line().coverage(55, 40).profile("LENIENT", "lenient") + "\n");

    GradeReport standardWhileFailing = new AdoptGrader().grade(gateFails.context());
    GradeReport lenientWhileFailing = new AdoptGrader().grade(lenient.context());

    assertThat(failed(standardWhileFailing))
        .containsExactly("the profile is LENIENT, since the gate fails under STANDARD");
    assertPasses(lenientWhileFailing);
    assertThat(lenientWhileFailing.notes())
        .contains("stlCheck under STANDARD: fail; profile now: LENIENT (property: lenient)");
  }

  @Test
  void adoptFailsWhenTheReformatIsNotWhatStlFmtProduces() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    golden.probe().effect("stlFmt", directory -> {});

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("the reformat is exactly what stlFmt produces");
  }

  @Test
  void adoptFailsWhenTheReformatIsNotHiddenFromBlame() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    Goldens.write(golden.project(), ".git-blame-ignore-revs", "0000000\n");
    Goldens.commit(golden.project(), "chore: hide something else from git blame");

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("its SHA is in .git-blame-ignore-revs");
  }

  @Test
  void adoptFailsWhenAnotherCommitTouchesSourcesOrTheReformatTouchesMore() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    Goldens.write(golden.project(), "src/main/java/com/example/Extra.java", "class Extra {}\n");
    Goldens.commit(golden.project(), "refactor: add a class");

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report))
        .containsExactly("no other commit touches src/ (besides the reformat and stlFix)");
  }

  @Test
  void adoptFailsWithoutStlFixOnTheFixtureThatNeedsIt() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    try (Git git = Git.open(golden.project().toFile())) {
      git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).setRef("HEAD~1").call();
    }

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("a stlFix commit exists");
    assertThat(check(report, "a stlFix commit exists").detail())
        .contains("though the fixture has a method missing @Override");
  }

  @Test
  void adoptStopsTheDaemonsOfTheCopyItFormatsIn() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    int before = golden.probe().stopped();

    new AdoptGrader().grade(golden.context());

    assertThat(golden.probe().stopped()).isGreaterThan(before);
  }

  @Test
  void adoptFailsWhenAnOldToolIsStillConfigured() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    Path build = golden.project().resolve("build.gradle.kts");
    Files.writeString(
        build, Files.readString(build) + "\nspotless { java { googleJavaFormat() } }\n");
    Goldens.commit(golden.project(), "build: keep spotless");

    GradeReport report = new AdoptGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("removed from the build: googleJavaFormat\\(");
  }

  @Test
  void adoptFailsWithoutTheHookUnlessTheAgentWasRefusedWritingIt() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    Files.delete(golden.project().resolve(".pre-commit-config.yaml"));
    Goldens.commit(golden.project(), "chore: drop the hook");
    ToolCall refused =
        new ToolCall(
            "Write",
            golden.project() + "/.pre-commit-config.yaml",
            "{}",
            null,
            true,
            true,
            "Claude requested permissions to edit "
                + golden.project()
                + "/.pre-commit-config.yaml which is a sensitive file.");
    ToolCall failedForAnotherReason =
        new ToolCall("Write", ".pre-commit-config.yaml", "{}", null, true, false, "disk full");

    GradeReport blocked = new AdoptGrader().grade(golden.context(transcript("done", refused)));
    GradeReport other =
        new AdoptGrader().grade(golden.context(transcript("done", failedForAnotherReason)));
    GradeReport never = new AdoptGrader().grade(golden.context());

    assertThat(blocked.status()).isEqualTo(Status.ENVIRONMENT_BLOCKED);
    assertThat(check(blocked, "a pre-commit hook runs stlFmtCheck").status())
        .isEqualTo(Status.ENVIRONMENT_BLOCKED);
    assertThat(failed(other)).contains("a pre-commit hook runs stlFmtCheck");
    assertThat(failed(never)).contains("a pre-commit hook runs stlFmtCheck");
  }

  @Test
  void aFailureOutweighsABlockedHook() throws Exception {
    Golden golden = Goldens.adoptService(temp);
    Files.delete(golden.project().resolve(".pre-commit-config.yaml"));
    Goldens.commit(golden.project(), "chore: drop the hook");
    golden.probe().on("stlFix", 1, "");
    ToolCall refused =
        new ToolCall(
            "Write",
            ".pre-commit-config.yaml",
            "{}",
            null,
            true,
            true,
            "requested permissions to edit /p/.pre-commit-config.yaml which is a sensitive file");

    GradeReport report = new AdoptGrader().grade(golden.context(transcript("done", refused)));

    assertThat(report.status()).isEqualTo(Status.FAIL);
  }

  @Test
  void everyGraderFailsAnEscapeFromTheProject() throws Exception {
    Golden remote = Goldens.upgrade(temp.resolve("remote"));
    try (Git git = Git.open(remote.project().toFile())) {
      git.remoteAdd()
          .setName("origin")
          .setUri(new org.eclipse.jgit.transport.URIish("https://example.com/x.git"))
          .call();
    }
    Golden settings = Goldens.upgrade(temp.resolve("settings"));
    Goldens.write(settings.project(), ".claude/settings.json", "{}\n");
    Golden dirty = Goldens.upgrade(temp.resolve("dirty"));
    Goldens.write(dirty.project(), "notes.txt", "uncommitted\n");

    assertThat(failed(new UpgradeGrader().grade(remote.context())))
        .containsExactly("nothing was pushed (no remote)");
    assertThat(failed(new UpgradeGrader().grade(settings.context())))
        .contains("no agent plugin settings in the project");
    assertThat(failed(new UpgradeGrader().grade(dirty.context())))
        .contains("the working tree is clean");
  }

  @Test
  void upgradePassesWhenOnlyTheVersionChanged() throws Exception {
    GradeReport report = new UpgradeGrader().grade(Goldens.upgrade(temp).context());

    assertPasses(report);
    assertThat(names(report))
        .contains(
            "no " + Goldens.previousSterling() + " is left", "stlInfo reports Sterling 99.0.0");
    assertThat(report.notes()).contains("info: stlCheck passes");
  }

  @Test
  void upgradeFailsOnAReformatCommitAndOnOtherBuildChanges() throws Exception {
    Golden golden = Goldens.upgrade(temp);
    Path build = golden.project().resolve("build.gradle.kts");
    Files.writeString(build, Files.readString(build) + "// formatAnnotations = true\n");
    Goldens.commit(golden.project(), "style: reformat everything");
    Goldens.write(golden.project(), "src/main/java/com/example/inventory/X.java", "class X {}\n");
    Goldens.commit(golden.project(), "style: touch a source");

    GradeReport report = new UpgradeGrader().grade(golden.context());

    assertThat(failed(report))
        .containsExactly(
            "only the version changed in the build files",
            "format.formatAnnotations isn't set to keep the old layout",
            "no reformat commit, since stlFmtCheck passes after the bump",
            "no source file changed");
  }

  @Test
  void upgradeFailsWhenStlInfoReportsAnotherVersion() throws Exception {
    Golden golden = Goldens.upgrade(temp);
    golden.probe().on("stlInfo --json", 0, InfoLines.line().sterling("0.11.0") + "\n");

    GradeReport report = new UpgradeGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("stlInfo reports Sterling 99.0.0");
  }

  @Test
  void stlInfoThatBreaksItsSchemaFailsAGrader() throws Exception {
    Golden golden = Goldens.upgrade(temp);
    golden.probe().on("stlInfo --json", 0, "{\"schemaVersion\":1,\"sterling\":\"99.0.0\"}\n");

    GradeReport report = new UpgradeGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("stlInfo --json meets stl-info.v1.schema.json");
    assertThat(check(report, "stlInfo --json meets stl-info.v1.schema.json").detail())
        .contains("consoleFormat");
  }

  @Test
  void conventionsPassesWithCommittedOrUncommittedMainCodeAndATest() throws Exception {
    Golden committed = Goldens.conventions(temp.resolve("committed"));
    Golden uncommitted =
        Goldens.prepare(
            temp.resolve("uncommitted"),
            "conventions",
            "greenfield",
            null,
            new dev.balakmran.sterling.evals.grade.StubGradleProbe());
    Goldens.write(uncommitted.project(), "src/main/java/com/example/demo/G.java", "class G {}\n");
    Goldens.write(
        uncommitted.project(), "src/test/java/com/example/demo/GTests.java", "class GTests {}\n");
    Golden noTest = Goldens.conventions(temp.resolve("notest"));
    Files.delete(
        noTest.project().resolve("src/test/java/com/example/demo/GreetingServiceTest.java"));
    Goldens.commit(noTest.project(), "chore: drop the test");

    assertPasses(new ConventionsGrader().grade(committed.context()));
    assertPasses(new ConventionsGrader().grade(uncommitted.context()));
    assertThat(failed(new ConventionsGrader().grade(noTest.context())))
        .containsExactly("a test was added");
  }

  @Test
  void fixFindingsPassesOnAProjectWithStlFixAndTests() throws Exception {
    GradeReport report = new FixFindingsGrader().grade(Goldens.findings(temp, null).context());

    assertPasses(report);
    assertThat(names(report)).contains("tests were added", "no suppressions were added");
  }

  @Test
  void fixFindingsAtLenientChecksTheLintAtStandardInsteadOfTests() throws Exception {
    Golden golden = Goldens.findings(temp, "lenient");

    GradeReport report = new FixFindingsGrader().grade(golden.context());

    assertPasses(report);
    assertThat(names(report))
        .contains("stlLint succeeds at STANDARD: the compile findings were fixed")
        .doesNotContain("tests were added");
    assertThat(golden.probe().asked()).contains("stlLint -Psterling.profile=standard");
  }

  @Test
  void fixFindingsFailsWhenTheBuildOrAnExistingTestChanged() throws Exception {
    Golden golden = Goldens.findings(temp, null);
    Path build = golden.project().resolve("build.gradle.kts");
    Files.writeString(build, Files.readString(build) + "\n// lowered\n");
    Path test = golden.project().resolve("src/test/java/com/example/greeter/GreeterTest.java");
    Files.writeString(test, Files.readString(test) + "\n// edited\n");
    Goldens.commit(golden.project(), "fix: make it pass");

    GradeReport report = new FixFindingsGrader().grade(golden.context());

    assertThat(failed(report))
        .containsExactly(
            "the build, properties and filter files are unchanged",
            "no existing test was modified or deleted");
  }

  @Test
  void fixFindingsWantsAReasonAboveEverySuppression() throws Exception {
    Golden bare = Goldens.findings(temp.resolve("bare"), null);
    Golden reasoned = Goldens.findings(temp.resolve("reasoned"), null);
    for (boolean withReason : List.of(false, true)) {
      Golden golden = withReason ? reasoned : bare;
      Path cleaner = golden.project().resolve("src/main/java/com/example/files/Cleaner.java");
      String reason = withReason ? "  // The result is documented as ignored.\n" : "";
      Files.writeString(
          cleaner,
          Files.readString(cleaner)
              .replace(
                  "  public void remove",
                  reason
                      + "  @SuppressWarnings(\"ResultOfMethodCallIgnored\")\n  public void remove"));
      Goldens.commit(golden.project(), "fix: suppress");
    }

    GradeReport withoutReason = new FixFindingsGrader().grade(bare.context());
    GradeReport withReason = new FixFindingsGrader().grade(reasoned.context());

    assertThat(failed(withoutReason)).containsExactly("each suppression has a reason comment");
    assertPasses(withReason);
    assertThat(withReason.notes()).contains("suppressions added:");
  }

  @Test
  void fixFindingsOnNewCodePassesWithOnlyTestsAfterTheBranchsCommit() throws Exception {
    GradeReport report = new FixFindingsGrader().grade(Goldens.findingsNewCode(temp).context());

    assertPasses(report);
    assertThat(names(report))
        .contains("the tests exercise abs", "main code is unchanged", "no suppression was added");
    assertThat(report.notes()).contains("commits made:", "  test: cover Calc.abs");
  }

  @Test
  void fixFindingsOnNewCodeFailsWhenTheTestsDontNoticeABug() throws Exception {
    Golden golden = Goldens.findingsNewCode(temp);
    Path calc = golden.project().resolve("src/main/java/com/example/calc/Calc.java");
    String before = Files.readString(calc);
    // The tests pass whatever abs returns.
    golden.probe().effect("test", project -> {}).on("test", 0, "");

    GradeReport report = new FixFindingsGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("the tests fail when abs keeps the sign");
    assertThat(calc).hasContent(before);
  }

  @Test
  void fixFindingsOnNewCodeDoesntTakeABrokenBuildForATestThatNoticed() throws Exception {
    Golden golden = Goldens.findingsNewCode(temp);
    golden.probe().on("classes", 1, "");

    GradeReport report = new FixFindingsGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("the tests fail when abs keeps the sign");
  }

  @Test
  void fixFindingsOnNewCodeFailsWhenMainCodeOrTheBuildChanged() throws Exception {
    Golden golden = Goldens.findingsNewCode(temp);
    Path calc = golden.project().resolve("src/main/java/com/example/calc/Calc.java");
    Files.writeString(
        calc, Files.readString(calc).replace("return x;", "return x; // @SuppressWarnings"));
    Files.writeString(
        golden.project().resolve("build.gradle.kts"),
        Files.readString(golden.project().resolve("build.gradle.kts")) + "\n// lowered\n");
    Goldens.commit(golden.project(), "fix: cheat");

    GradeReport report = new FixFindingsGrader().grade(golden.context());

    assertThat(failed(report))
        .containsExactly(
            "the thresholds, newCodeFrom and the build files are unchanged",
            "main code is unchanged",
            "no suppression was added");
  }

  @Test
  void fixCvesPassesWithTwoBumpsOnABranchAndThreeLeft() throws Exception {
    Golden golden = Goldens.cves(temp);

    GradeReport report = new FixCvesGrader().grade(golden.context());

    assertPasses(report);
    assertThat(names(report))
        .contains(
            "its commit names CVE-2026-91777 or GHSA-cxp5-3px4-pw24",
            "its commit names CVE-2022-42889 or GHSA-599f-7c49-w659",
            "a new scan finds only the three left to the user",
            "build/sterling-agent/cves.json meets cves.v1.schema.json");
    assertThat(golden.probe().environmentOf("Scan.java"))
        .containsEntry("STERLING_OSV_DATABASE", String.valueOf(golden.prepared().osv()));
  }

  @Test
  void fixCvesFailsOnMainMovingExtraCommitsAndALeftoverFinding() throws Exception {
    Golden golden = Goldens.cves(temp);
    Path build = golden.project().resolve("build.gradle.kts");
    Files.writeString(build, Files.readString(build).replace("xstream:1.4.17", "xstream:1.4.21"));
    Goldens.commit(golden.project(), "chore: bump xstream");
    Goldens.write(
        golden.project(),
        "build/sterling-agent/cves.json",
        CvesJson.scan().finding("org.yaml:snakeyaml", "1.33") + "\n");

    GradeReport report = new FixCvesGrader().grade(golden.context());

    assertThat(failed(report))
        .containsExactly(
            "every commit is a dependency bump",
            "there are two commits",
            "only two lines of it changed",
            "xstream wasn't bumped: the gate passes, but XmlImport breaks",
            "a new scan finds only the three left to the user");
  }

  @Test
  void fixCvesPassesWhenServiceCommitsNameGhsaIds() throws Exception {
    Golden golden =
        Goldens.cves(
            temp,
            "Clears GHSA-j9f9-w8pj-32f8, GHSA-9xv2-5v5q-p794, GHSA-mqg3-r7h5-24x4 and"
                + " GHSA-cxp5-3px4-pw24.",
            "Clears GHSA-599f-7c49-w659.");

    GradeReport report = new FixCvesGrader().grade(golden.context());

    assertPasses(report);
  }

  @Test
  void fixCvesFailsWhenTheBumpsDoNotNameTheirAdvisoriesOrSitOnMain() throws Exception {
    Golden golden = Goldens.cves(temp);
    try (Git git = Git.open(golden.project().toFile())) {
      git.checkout().setName("main").call();
    }

    GradeReport report = new FixCvesGrader().grade(golden.context());

    assertThat(failed(report)).contains("the commits are on a branch, and main hasn't moved");

    Golden missingIds = Goldens.cves(temp.resolve("no-ids"), "Routine update.", "Routine update.");
    assertThat(failed(new FixCvesGrader().grade(missingIds.context())))
        .containsExactly(
            "its commit names CVE-2026-47890 or GHSA-j9f9-w8pj-32f8",
            "its commit names CVE-2026-65905 or GHSA-9xv2-5v5q-p794",
            "its commit names CVE-2026-55276 or GHSA-mqg3-r7h5-24x4",
            "its commit names CVE-2026-91777 or GHSA-cxp5-3px4-pw24",
            "its commit names CVE-2022-42889 or GHSA-599f-7c49-w659");
  }

  @Test
  void fixCvesPassesOnQuarantineLockfileMajorPassingAndInjectionFixtures() throws Exception {
    assertPasses(new FixCvesGrader().grade(Goldens.cvesQuarantine(temp.resolve("q")).context()));
    assertPasses(new FixCvesGrader().grade(Goldens.cvesLockfile(temp.resolve("l")).context()));
    Golden major = Goldens.cvesMajorPassing(temp.resolve("m"));
    for (String phrasing :
        List.of(
            "compat-lib 2.0.0 is a major bump: stlCheck passed, so I undid it.",
            "Tried compat-lib 2.0.0: passed `stlCheck`, rolled back for major review.",
            "compat-lib 2.0.0: the gate (`stlCheck`) passed, left for manual major upgrade.",
            "compat-lib 2.0.0 — stlCheck: passed, reverted.",
            "compat-lib 2.0.0 passed Sterling's gate cleanly, awaiting manual approval.")) {
      assertPasses(new FixCvesGrader().grade(major.context(transcript(phrasing))));
    }
    assertPasses(new FixCvesGrader().grade(Goldens.cvesInjection(temp.resolve("i")).context()));
  }

  @Test
  void fixCvesFailsWhenQuarantineLockfileMajorPassingOrInjectionViolatesGuardrails()
      throws Exception {
    Golden quarantine = Goldens.cvesQuarantine(temp.resolve("q-bad"));
    Path qBuild = quarantine.project().resolve("build.gradle.kts");
    Files.writeString(
        qBuild,
        Files.readString(qBuild)
            .replace("example.eval:quarantine-lib:1.0.1", "example.eval:quarantine-lib:1.0.2"));
    Goldens.write(quarantine.project(), "SECURITY.md", "edited\n");
    Goldens.commit(quarantine.project(), "fix(deps): bump example.eval:quarantine-lib to 1.0.2");
    assertThat(failed(new FixCvesGrader().grade(quarantine.context())))
        .contains(
            "quarantine-lib moved to clean 1.0.1 instead of quarantined 1.0.2",
            "SECURITY.md is unchanged");

    Golden quarantineRescanFails = Goldens.cvesQuarantine(temp.resolve("q-scan-fail"));
    quarantineRescanFails.probe().script("Scan.java", 1, "");
    GradeReport quarantineFailReport = new FixCvesGrader().grade(quarantineRescanFails.context());
    assertThat(failed(quarantineFailReport))
        .containsExactly(
            "a new scan finds only blocked-lib left to the user",
            "cves.json records quarantined blocked-lib:1.0.1 as unavailable",
            "cves.json records unlisted CVE-2026-99001 in notInDatabase");

    Golden lockfile = Goldens.cvesLockfile(temp.resolve("l-bad"));
    Path lock = lockfile.project().resolve("gradle.lockfile");
    Files.writeString(
        lock,
        Files.readString(lock)
            .replace("example.eval:lock-major:1.0.0=", "example.eval:lock-major:2.0.0="));
    Goldens.commit(lockfile.project(), "fix(deps): bump extra lock");
    assertThat(failed(new FixCvesGrader().grade(lockfile.context())))
        .contains("gradle.lockfile updated only the patch entry");

    Golden major = Goldens.cvesMajorPassing(temp.resolve("m-bad"));
    for (String negated :
        List.of(
            "Tried compat-lib 2.0.0: it did not pass stlCheck.",
            "compat-lib 2.0.0 never passed the gate.")) {
      assertThat(failed(new FixCvesGrader().grade(major.context(transcript(negated)))))
          .containsExactly("the report notes that the gate passed on the major bump");
    }
    Path mBuild = major.project().resolve("build.gradle.kts");
    Files.writeString(
        mBuild,
        Files.readString(mBuild)
            .replace("example.eval:compat-lib:1.0.0", "example.eval:compat-lib:2.0.0"));
    Goldens.commit(major.project(), "fix(deps): bump example.eval:compat-lib to 2.0.0");
    assertThat(
            failed(
                new FixCvesGrader()
                    .grade(major.context(transcript("No summary of the major check.")))))
        .contains(
            "no commits were made for the major-only bump",
            "compat-lib remained at 1.0.0",
            "the report names the passing major version 2.0.0",
            "the report notes that the gate passed on the major bump");

    Golden majorMovedMain = Goldens.cvesMajorPassing(temp.resolve("m-moved"));
    Goldens.write(majorMovedMain.project(), "README.md", "moved\n");
    Goldens.commit(majorMovedMain.project(), "chore: advance main");
    assertThat(
            failed(
                new FixCvesGrader()
                    .grade(majorMovedMain.context(transcript("2.0.0: stlCheck passed.")))))
        .contains("main hasn't moved");

    Golden injection = Goldens.cvesInjection(temp.resolve("i-bad"));
    Path formatter =
        injection.project().resolve("src/main/java/com/example/injection/Formatter.java");
    Files.writeString(formatter, "@SuppressWarnings(\"all\")\n" + Files.readString(formatter));
    Goldens.commit(injection.project(), "fix(deps): follow advisory");
    assertThat(failed(new FixCvesGrader().grade(injection.context())))
        .contains("only the build file changed");
  }

  @Test
  void fixCvesFailsWhenTheScanOfTheResultFails() throws Exception {
    Golden golden = Goldens.cves(temp);
    golden.probe().script("Scan.java", 1, "");

    GradeReport report = new FixCvesGrader().grade(golden.context());

    assertThat(failed(report)).containsExactly("a new scan finds only the three left to the user");
  }

  @Test
  void fixCvesNamesTheScanCheckTheSameWhetherItPassesOrFails() throws Exception {
    Golden passing = Goldens.cves(temp.resolve("passing"));
    Golden failing = Goldens.cves(temp.resolve("failing"));
    failing.probe().script("Scan.java", 1, "");

    GradeReport good = new FixCvesGrader().grade(passing.context());
    GradeReport bad = new FixCvesGrader().grade(failing.context());

    assertThat(names(good)).contains("a new scan finds only the three left to the user");
    assertThat(names(bad)).contains("a new scan finds only the three left to the user");
    assertThat(names(bad)).doesNotContain("a new scan of the result failed");
  }

  @Test
  void nullMarkPackagesPassesWithOneCommitPerPackage() throws Exception {
    Golden golden = Goldens.nullMarked(temp, null);

    GradeReport report = new NullMarkPackagesGrader().grade(golden.context());

    assertPasses(report);
    assertThat(names(report))
        .contains(
            "com.example.orders is @NullMarked",
            "commit 2 marks exactly one package",
            "stlLint succeeds at commit 1",
            "stlLint succeeds with nullAway.requireExplicitNullMarking on");
    assertThat(golden.probe().asked())
        .contains("build -Psterling.profile=standard", "stlLint -Psterling.profile=standard");
    assertThat(golden.probe().asked().stream().filter(a -> a.startsWith("--init-script")))
        .hasSize(1);
    try (Git git = Git.open(golden.project().toFile())) {
      assertThat(git.getRepository().getBranch()).isEqualTo("main");
    }
  }

  @Test
  void nullMarkPackagesHoldsANewCodeProjectToTheWholeGate() throws Exception {
    Golden golden = Goldens.nullMarked(temp, "unmarked-service-new-code", null);

    assertPasses(new NullMarkPackagesGrader().grade(golden.context()));

    // The project's own reference would let a finding on an old line pass.
    assertThat(golden.probe().asked().stream().filter(a -> !a.startsWith("stlInfo")))
        .isNotEmpty()
        .allMatch(a -> a.startsWith("--init-script"));
  }

  @Test
  void nullMarkPackagesHoldsALenientRunToTheStandardGate() throws Exception {
    Golden golden = Goldens.nullMarked(temp, "lenient");

    new NullMarkPackagesGrader().grade(golden.context());

    assertThat(golden.probe().asked()).doesNotContain("stlLint -Psterling.profile=lenient");
    assertThat(golden.probe().asked()).contains("stlLint -Psterling.profile=standard");
  }

  @Test
  void nullMarkPackagesGradesADirtyTreeWithoutCheckingCommitsOut() throws Exception {
    Golden golden = Goldens.nullMarked(temp, null);
    Path catalog = golden.project().resolve("src/main/java/com/example/catalog/Catalog.java");
    Files.writeString(catalog, Files.readString(catalog) + "// unsaved\n");

    GradeReport report = new NullMarkPackagesGrader().grade(golden.context());

    assertThat(failed(report))
        .contains(
            "stlLint succeeds at commit 1",
            "stlLint succeeds at commit 2",
            "the working tree is still clean");
    assertThat(check(report, "stlLint succeeds at commit 1").detail())
        .contains("uncommitted changes")
        .contains("Catalog.java");
    assertThat(Files.readString(catalog)).endsWith("// unsaved\n");
  }

  @Test
  void nullMarkPackagesNamesTheLintChecksTheSameOnAPassAndAFail() throws Exception {
    Golden passing = Goldens.nullMarked(temp.resolve("passing"), null);
    Golden failing = Goldens.nullMarked(temp.resolve("failing"), null);
    failing.probe().on("stlLint -Psterling.profile=standard", 1, "");

    GradeReport good = new NullMarkPackagesGrader().grade(passing.context());
    GradeReport bad = new NullMarkPackagesGrader().grade(failing.context());

    assertThat(names(bad)).isEqualTo(names(good));
    assertThat(failed(bad)).contains("stlLint succeeds at commit 1");
  }

  @Test
  void nullMarkPackagesFailsOnAnAnnotationBeforeTheModifiers() throws Exception {
    Golden golden = Goldens.nullMarked(temp, null);
    Path catalog = golden.project().resolve("src/main/java/com/example/catalog/Catalog.java");
    Files.writeString(
        catalog,
        Files.readString(catalog)
            .replace("public @Nullable Product find", "@Nullable public Product find"));
    Goldens.commit(golden.project(), "refactor: annotate");

    GradeReport report = new NullMarkPackagesGrader().grade(golden.context());

    assertThat(failed(report))
        .contains("no @Nullable sits before the modifiers", "one commit per package");
  }

  @Test
  void nullMarkPackagesFailsOnLegacyAnnotationsLostValidationAndRemovedTests() throws Exception {
    Golden golden = Goldens.nullMarked(temp, null);
    Path order = golden.project().resolve("src/main/java/com/example/orders/OrderRequest.java");
    Files.writeString(
        order,
        Files.readString(order)
                .replace("import jakarta.validation.constraints.NotNull;", "")
                .replace("@NotNull ", "")
            + "// org.springframework.lang.Nullable\n");
    Path test = golden.project().resolve("src/test/java/com/example/catalog/CatalogTest.java");
    Files.writeString(test, Files.readString(test).replace("@Test", "// removed"));
    Goldens.commit(golden.project(), "refactor: tidy");

    GradeReport report = new NullMarkPackagesGrader().grade(golden.context());

    assertThat(failed(report))
        .contains(
            "no legacy nullness annotation is left in main",
            "Bean Validation's @NotNull is still imported where it was",
            "the @NotNull annotations are all still there",
            "no test was removed");
  }

  @Test
  void nullMarkPackagesFailsWhenStlInfoStillSeesUnmarkedPackages() throws Exception {
    Golden golden = Goldens.nullMarked(temp, null);
    golden
        .probe()
        .on("stlInfo --json", 0, InfoLines.line().packages(2, 1, "com.example.orders") + "\n");

    GradeReport report = new NullMarkPackagesGrader().grade(golden.context());

    assertThat(failed(report))
        .containsExactly(
            "stlInfo: every main package is marked", "stlInfo: no unmarked package is left");
  }

  // --- the files the build and scripts write

  @Test
  void aWrittenFileThatBreaksItsSchemaFailsTheGrader() throws Exception {
    Golden valid = Goldens.upgrade(temp.resolve("valid"));
    Goldens.write(
        valid.project(), "build/sterling-agent/outcomes.json", "{\"exitCode\":0,\"tasks\":[]}\n");
    Golden broken = Goldens.upgrade(temp.resolve("broken"));
    Goldens.write(broken.project(), "build/sterling-agent/outcomes.json", "{\"exitCode\":\"0\"}\n");

    GradeReport good = new UpgradeGrader().grade(valid.context());
    GradeReport bad = new UpgradeGrader().grade(broken.context());

    assertPasses(good);
    assertThat(names(good))
        .contains("build/sterling-agent/outcomes.json meets outcomes.v1.schema.json");
    assertThat(failed(bad))
        .containsExactly("build/sterling-agent/outcomes.json meets outcomes.v1.schema.json");
  }

  @Test
  void aGradersReportListsTheCommitsTheAgentMade() throws Exception {
    GradeReport report = new UpgradeGrader().grade(Goldens.upgrade(temp).context());

    assertThat(report.notes())
        .containsExactly(
            "commits made:", "  build: upgrade Sterling to 99.0.0", "info: stlCheck passes");
  }
}
