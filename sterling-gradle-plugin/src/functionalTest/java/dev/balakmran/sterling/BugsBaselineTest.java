package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code stlBugsBaseline}, which writes SpotBugs' findings to the baseline {@code stlBugs} reads.
 */
class BugsBaselineTest {
  private static final String BASELINE_TASK = ":stlBugsBaseline";
  private static final String SCAN = ":stlBugsBaselineScan";
  private static final String SPOTBUGS = ":spotbugsMain";
  private static final String BASELINE = "config/spotbugs/baseline.xml";
  private static final String BASELINE_SETTING =
      "sterling { spotbugs { baselineFile = file(\"" + BASELINE + "\") } }\n";

  // Dereferences a value that is always null, on line 6.
  private static final String BAD =
      """
      package app;

      public class Bad {
        public int length() {
          String text = null;
          return text.length();
        }
      }
      """;

  private static final String PLUGINS =
      """
      plugins {
          java
          id("dev.balakmran.sterling")
      }

      repositories { mavenCentral() }

      sterling { coverage { enabled = false } }
      """;

  @TempDir Path dir;

  private Fixture fixture(String sterling) {
    return new Fixture(dir).file("build.gradle.kts", PLUGINS + sterling);
  }

  private static String bad(String name) {
    return BAD.replace("Bad", name);
  }

  private static long bugs(String baseline) {
    return baseline.lines().filter(line -> line.strip().startsWith("<BugInstance ")).count();
  }

  @Test
  void theBaselineAcceptsTodaysFindingsSoOnlyANewOneFailsAndARefreshFollowsTheCode()
      throws IOException {
    Fixture fixture =
        fixture(BASELINE_SETTING)
            .file("src/main/java/app/One.java", bad("One"))
            .file("src/main/java/app/Two.java", bad("Two"));

    BuildResult written = fixture.build("stlBugsBaseline");

    assertThat(outcome(written, BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(written.getOutput())
        .contains("Wrote 2 SpotBugs findings to config/spotbugs/baseline.xml.")
        .doesNotContain("[SpotBugs:");
    assertThat(bugs(fixture.read(BASELINE))).isEqualTo(2);
    // Its scan has no summary, writes none of spotbugsMain's reports and adds nothing to findings.
    assertThat(dir.resolve("build/reports/spotbugs/main.xml")).doesNotExist();
    assertThat(FindingsTest.findings(fixture.read("build/sterling/findings.json")))
        .noneMatch(row -> row.startsWith("SpotBugs "));
    assertThat(outcome(fixture.build("stlBugs"), SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);

    fixture.file("src/main/java/app/Three.java", bad("Three"));
    BuildResult added = fixture.buildAndFail("stlBugs");

    assertThat(outcome(added, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(added.getOutput())
        .contains("src/main/java/app/Three.java:6 [SpotBugs:")
        .doesNotContain("app/One.java")
        .doesNotContain("app/Two.java");

    fixture.build("stlBugsBaseline");
    assertThat(bugs(fixture.read(BASELINE))).isEqualTo(3);
    assertThat(outcome(fixture.build("stlBugs"), SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);

    Files.delete(dir.resolve("src/main/java/app/One.java"));
    fixture.build("stlBugsBaseline");

    assertThat(bugs(fixture.read(BASELINE))).isEqualTo(2);
    assertThat(fixture.read(BASELINE)).doesNotContain("app.One").contains("app.Three");
  }

  @Test
  void aRefreshWithNothingChangedRewritesTheSameBytes() throws IOException {
    Fixture fixture =
        fixture(BASELINE_SETTING)
            .file("src/main/java/app/One.java", bad("One"))
            .file("src/main/java/app/Two.java", bad("Two"));
    fixture.build("stlBugsBaseline");
    byte[] first = Files.readAllBytes(dir.resolve(BASELINE));

    BuildResult second = fixture.build("stlBugsBaseline");

    assertThat(outcome(second, BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(Files.readAllBytes(dir.resolve(BASELINE))).isEqualTo(first);
    String baseline = fixture.read(BASELINE);
    assertThat(baseline)
        .startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<BugCollection>\n")
        .doesNotContain("\r")
        .doesNotContain("timestamp")
        .doesNotContain("<Project")
        .doesNotContain("<FindBugsSummary")
        .doesNotContain(dir.toRealPath().toString())
        .doesNotContain(dir.toString());
    assertThat(baseline.indexOf("app.One")).isLessThan(baseline.indexOf("app.Two"));
  }

  @Test
  void withoutABaselineSettingItFailsBeforeAnythingCompilesNamingTheSetting() {
    BuildResult result =
        fixture("").file("src/main/java/app/Bad.java", BAD).buildAndFail("stlBugsBaseline");

    assertThat(outcome(result, BASELINE_TASK)).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, SCAN)).isNull();
    assertThat(outcome(result, ":compileJava")).isNull();
    assertThat(result.getOutput())
        .contains(
            "sterling { spotbugs { baselineFile = file(\"config/spotbugs/baseline.xml\") } }");
    assertThat(dir.resolve("build/sterling/spotbugs-baseline.xml")).doesNotExist();
  }

  @Test
  void aBaselineSetOnTheSpotbugsExtensionIsTheOneWritten() {
    Fixture fixture =
        fixture("spotbugs { baselineFile = file(\"spotbugs-known.xml\") }\n")
            .file("src/main/java/app/Bad.java", BAD);

    BuildResult result = fixture.build("stlBugsBaseline", "stlBugs");

    assertThat(outcome(result, BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(bugs(fixture.read("spotbugs-known.xml"))).isEqualTo(1);
  }

  @Test
  void withSpotbugsOffItIsSkipped() {
    BuildResult result =
        fixture(BASELINE_SETTING + "sterling { spotbugs { enabled = false } }\n")
            .file("src/main/java/app/Bad.java", BAD)
            .build("stlBugsBaseline");

    assertThat(outcome(result, BASELINE_TASK)).isEqualTo(TaskOutcome.SKIPPED);
    assertThat(outcome(result, SCAN)).isNull();
    assertThat(dir.resolve(BASELINE)).doesNotExist();
  }

  @Test
  void stlCheckNeverRunsIt() {
    Fixture fixture = fixture(BASELINE_SETTING).file("src/main/java/app/Bad.java", BAD);
    fixture.build("stlBugsBaseline");

    BuildResult result = fixture.build("stlCheck");

    assertThat(outcome(result, BASELINE_TASK)).isNull();
    assertThat(outcome(result, SCAN)).isNull();
    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void inOneBuildTheNewBaselineIsCheckedAndEachKindOfModuleIsHandled() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "settings.gradle.kts",
                """
                rootProject.name = "consumer"
                include("app", "empty", "clean", "docs")
                """)
            .file("app/build.gradle.kts", PLUGINS + BASELINE_SETTING)
            .file("app/src/main/java/app/Bad.java", BAD)
            .file("empty/build.gradle.kts", PLUGINS + BASELINE_SETTING)
            .file("clean/build.gradle.kts", PLUGINS + BASELINE_SETTING)
            .file("clean/src/main/java/app/Clean.java", "package app;\n\npublic class Clean {}\n")
            .file("docs/build.gradle.kts", "plugins { id(\"dev.balakmran.sterling\") }\n");

    BuildResult result = fixture.build("stlBugsBaseline", "stlBugs");

    assertThat(outcome(result, ":app" + BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":app" + SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(bugs(fixture.read("app/" + BASELINE))).isEqualTo(1);
    // No classes: spotbugsMain is NO-SOURCE and reads no baseline, so none is written.
    assertThat(outcome(result, ":empty" + BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":empty" + SPOTBUGS)).isEqualTo(TaskOutcome.NO_SOURCE);
    assertThat(dir.resolve("empty/" + BASELINE)).doesNotExist();
    assertThat(result.getOutput())
        .contains(
            "No classes for SpotBugs to analyze: empty/"
                + BASELINE
                + " wasn't written. Run :empty:stlBugsBaseline again once the project has"
                + " classes.");
    // Classes and no findings: spotbugsMain needs the file, so it's written empty.
    assertThat(outcome(result, ":clean" + SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("clean/" + BASELINE))
        .isEqualTo("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<BugCollection/>\n");
    assertThat(result.getOutput())
        .contains(
            "SpotBugs found nothing: wrote an empty baseline to clean/"
                + BASELINE
                + ", which spotbugsMain needs while spotbugs.baselineFile names it.")
        .doesNotContain("can go");
    assertThat(outcome(result, ":docs" + BASELINE_TASK)).isEqualTo(TaskOutcome.SKIPPED);
  }

  @Test
  void withoutClassesAnExistingBaselineIsLeftAsItIs() {
    String kept =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<BugCollection>\n  <!-- kept -->\n"
            + "</BugCollection>\n";
    Fixture fixture = fixture(BASELINE_SETTING).file(BASELINE, kept);

    BuildResult result = fixture.build("stlBugsBaseline");

    assertThat(outcome(result, BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput())
        .contains("No classes for SpotBugs to analyze: " + BASELINE + " was left as it is.");
    assertThat(fixture.read(BASELINE)).isEqualTo(kept);
  }

  @Test
  void theConfigurationCacheIsReused() {
    Fixture fixture = fixture(BASELINE_SETTING).file("src/main/java/app/Bad.java", BAD);
    fixture.build("stlBugsBaseline");

    BuildResult second = fixture.build("stlBugsBaseline");

    assertThat(second.getOutput()).contains("Reusing configuration cache.");
    assertThat(outcome(second, BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void theOldNamesRunTheNewTasksAndWarnOnEveryRun() {
    Fixture fixture = fixture(BASELINE_SETTING).file("src/main/java/app/Bad.java", BAD);

    BuildResult first = fixture.build("stlSecBaseline", "stlSec");

    assertThat(outcome(first, BASELINE_TASK)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(first, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(bugs(fixture.read(BASELINE))).isEqualTo(1);
    BuildResult second = fixture.build("stlSecBaseline", "stlSec");
    assertThat(second.getOutput()).contains("Reusing configuration cache.");
    for (BuildResult result : List.of(first, second)) {
      assertThat(result.getOutput())
          .contains(
              ":stlSecBaseline is deprecated and will be removed in a later Sterling release."
                  + " Run stlBugsBaseline instead.")
          .contains(
              ":stlSec is deprecated and will be removed in a later Sterling release. Run"
                  + " stlBugs instead.");
    }
  }

  @Test
  void aFindingFailsTheOldNameAndTheNewNamesDontWarn() {
    Fixture fixture = fixture("").file("src/main/java/app/Bad.java", BAD);

    BuildResult old = fixture.buildAndFail("stlSec");
    BuildResult current = fixture.buildAndFail("stlCheck");

    assertThat(outcome(old, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(old.getOutput()).contains("src/main/java/app/Bad.java:6 [SpotBugs:");
    assertThat(outcome(current, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(current.getOutput()).doesNotContain("is deprecated");
  }
}
