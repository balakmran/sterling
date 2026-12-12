package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SpotBugs and coverage findings in {@code build/sterling/findings.json}. */
class ToolFindingsTest {
  private static final String FILE = "build/sterling/findings.json";
  private static final String FINDINGS = ":stlFindings";
  private static final String SPOTBUGS = ":spotbugsMain";
  private static final String VERIFY = ":jacocoTestCoverageVerification";
  private static final String NEW_CODE = ":stlCovNewCode";
  private static final String NO_COVERAGE = "sterling { coverage { enabled = false } }\n";
  private static final String NO_SPOTBUGS = "sterling { spotbugs { enabled = false } }\n";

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

  // Fully covered by CALC_TEST.
  private static final String CALC =
      """
      package app;

      public class Calc {
        public int abs(int x) {
          if (x < 0) {
            return -x;
          }
          return x;
        }
      }
      """;

  private static final String CALC_TEST =
      """
      package app;

      import static org.junit.jupiter.api.Assertions.assertEquals;

      import org.junit.jupiter.api.Test;

      class CalcTest {
        @Test
        void abs() {
          assertEquals(1, new Calc().abs(-1));
          assertEquals(1, new Calc().abs(1));
        }
      }
      """;

  // Nothing tests Legacy.
  private static final String LEGACY =
      """
      package app;

      public class Legacy {
        public int a() {
          return 1;
        }

        public int b() {
          return 2;
        }
      }
      """;

  @TempDir Path dir;

  private Fixture fixture(String sterling) {
    return new Fixture(dir)
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }

            repositories { mavenCentral() }

            testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }

            """
                + sterling);
  }

  private List<String> findings(Fixture fixture) {
    return FindingsTest.findings(fixture.read(FILE));
  }

  private static String bad(int i) {
    return BAD.replace("Bad", "Bad" + i);
  }

  @Test
  void everySpotbugsFindingIsListedThenOnlyThoseMissingFromTheBaseline() {
    Fixture fixture = fixture(NO_COVERAGE);
    for (int i = 0; i < 50; i++) {
      fixture.file("src/main/java/app/Bad" + i + ".java", bad(i));
    }
    fixture.buildAndFail("stlBugs");
    String baseline = fixture.read("build/reports/spotbugs/main.xml");
    for (int i = 50; i < 60; i++) {
      fixture.file("src/main/java/app/Bad" + i + ".java", bad(i));
    }

    BuildResult all = fixture.buildAndFail("stlBugs");

    assertThat(outcome(all, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(all, FINDINGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture))
        .hasSize(60)
        .allMatch(row ->
            row.matches("SpotBugs [A-Z_]+ error src/main/java/app/Bad\\d+\\.java:6 " + SPOTBUGS));

    fixture
        .file("config/spotbugs/baseline.xml", baseline)
        .file(
            "build.gradle.kts",
            fixture.read("build.gradle.kts")
                + "sterling { spotbugs { baselineFile = file(\"config/spotbugs/baseline.xml\") } }\n");
    fixture.buildAndFail("stlBugs");

    assertThat(findings(fixture))
        .hasSize(10)
        .allMatch(
            row -> row.matches("SpotBugs [A-Z_]+ error src/main/java/app/Bad5\\d\\.java:6 .*"));
  }

  @Test
  void stlCheckStoppedBySpotbugsStillWritesItsFindings() {
    Fixture fixture = fixture(NO_COVERAGE).file("src/main/java/app/Bad.java", BAD);

    BuildResult result = fixture.buildAndFail("stlCheck");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, FINDINGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture))
        .singleElement()
        .matches(row ->
            row.matches("SpotBugs [A-Z_]+ error src/main/java/app/Bad\\.java:6 :spotbugsMain"));
  }

  @Test
  void turningSpotbugsOffDropsItsFindingsThoughItsReportIsLeft() {
    Fixture fixture = fixture(NO_COVERAGE).file("src/main/java/app/Bad.java", BAD);
    fixture.buildAndFail("stlBugs");
    fixture.file("build.gradle.kts", fixture.read("build.gradle.kts") + NO_SPOTBUGS);

    BuildResult result = fixture.build("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isNull();
    assertThat(outcome(result, FINDINGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(dir.resolve("build/reports/spotbugs/main.xml")).exists();
    assertThat(findings(fixture)).isEmpty();
  }

  @Test
  void wholeProjectCoverageBelowTheThresholdListsTheTotalAndTheFiles() {
    Fixture fixture =
        fixture(NO_SPOTBUGS)
            .file("src/main/java/app/Calc.java", CALC)
            .file("src/main/java/app/Legacy.java", LEGACY)
            .file("src/test/java/app/CalcTest.java", CALC_TEST);

    BuildResult result = fixture.buildAndFail("stlCov");

    assertThat(outcome(result, VERIFY)).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, FINDINGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture))
        .containsExactly(
            "JaCoCo INSTRUCTION error src/main/java/app/Legacy.java:null " + VERIFY,
            "JaCoCo INSTRUCTION error null:null " + VERIFY);

    fixture.file("build.gradle.kts", fixture.read("build.gradle.kts") + NO_COVERAGE);
    fixture.build("stlCov");

    assertThat(findings(fixture)).isEmpty();
  }

  @Test
  void coverageFixedAfterAFailureClearsItsFindings() {
    Fixture fixture =
        fixture(NO_SPOTBUGS)
            .file("src/main/java/app/Calc.java", CALC)
            .file("src/main/java/app/Legacy.java", LEGACY)
            .file("src/test/java/app/CalcTest.java", CALC_TEST);
    fixture.buildAndFail("stlCov");
    assertThat(findings(fixture)).isNotEmpty();
    fixture.file(
        "src/test/java/app/LegacyTest.java",
        """
        package app;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class LegacyTest {
          @Test
          void both() {
            assertEquals(3, new Legacy().a() + new Legacy().b());
          }
        }
        """);

    BuildResult result = fixture.build("stlCov");

    assertThat(outcome(result, VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":stlCovSummary")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture)).isEmpty();
  }

  @Test
  void codeThatNoTestRanIsAFindingWithNoRule() {
    Fixture fixture = fixture(NO_SPOTBUGS).file("src/main/java/app/Calc.java", CALC);

    fixture.buildAndFail("stlCov");

    assertThat(findings(fixture)).contains("JaCoCo null error null:null " + VERIFY);
  }

  // A project with Calc and its test committed on main, and a feature branch from it.
  private Fixture committed(GitRepo repo, String sterling, String... extra) {
    Fixture fixture =
        fixture(NO_SPOTBUGS + sterling)
            .file("src/main/java/app/Calc.java", CALC)
            .file("src/test/java/app/CalcTest.java", CALC_TEST);
    for (int i = 0; i < extra.length; i += 2) {
      fixture.file(extra[i], extra[i + 1]);
    }
    repo.write(".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\n")
        .commitAll("base")
        .branch("feature");
    return fixture;
  }

  @Test
  void everyUncoveredNewLineIsListedThoughTheConsoleStopsAtFifty() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = committed(repo, "");
      // The whole project's findings, which must not outlive the switch to new code.
      fixture.file("src/main/java/app/Legacy.java", LEGACY).buildAndFail("stlCov");
      assertThat(findings(fixture)).isNotEmpty().allMatch(row -> row.endsWith(VERIFY));

      String big =
          "package app;\n\npublic class Big {\n  public int sum(int x) {\n    int s = x;\n"
              + "    s += 1;\n".repeat(60)
              + "    return s;\n  }\n}\n";
      fixture
          .file("src/main/java/app/Big.java", big)
          .file(
              "build.gradle.kts",
              fixture.read("build.gradle.kts")
                  + "sterling { coverage { newCodeFrom = \"main\" } }\n");
      repo.commitAll("add Big and Legacy");

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(result, FINDINGS)).isEqualTo(TaskOutcome.SUCCESS);
      List<String> rows = findings(fixture);
      assertThat(rows).allMatch(row -> row.endsWith(NEW_CODE));
      assertThat(rows).contains("JaCoCo INSTRUCTION error null:null " + NEW_CODE);
      List<Integer> sumLines = IntStream.rangeClosed(5, 66).boxed().toList();
      assertThat(rows)
          .containsAll(
              sumLines.stream()
                  .map(line ->
                      "JaCoCo INSTRUCTION error src/main/java/app/Big.java:"
                          + line
                          + " "
                          + NEW_CODE)
                  .toList());
      assertThat(result.getOutput().lines().filter(line -> line.contains(" [JaCoCo:"))).hasSize(50);
    }
  }

  @Test
  void aFloorAloneBelowListsTheTenFilesThatMissMost() {
    try (GitRepo repo = new GitRepo(dir)) {
      String[] legacy = new String[24];
      for (int i = 0; i < 12; i++) {
        legacy[2 * i] = "src/main/java/app/Legacy" + i + ".java";
        legacy[2 * i + 1] = LEGACY.replace("Legacy", "Legacy" + i);
      }
      Fixture fixture =
          committed(
              repo,
              "sterling { coverage { newCodeFrom = \"main\"; instructionFloor = 90 } }\n",
              legacy);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      List<String> rows = findings(fixture);
      assertThat(rows).hasSize(11).contains("JaCoCo INSTRUCTION error null:null " + NEW_CODE);
      assertThat(rows.stream().filter(row -> row.contains("/Legacy"))).hasSize(10);
    }
  }

  @Test
  void newCodeThatCantBeMeasuredIsAFindingWithNoRule() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          committed(repo, "sterling { coverage { newCodeFrom = \"origin/mian\" } }\n");

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(findings(fixture)).containsExactly("JaCoCo null error null:null " + NEW_CODE);
      assertThat(fixture.read(FILE)).contains("origin/mian, which git can't find");
    }
  }

  @Test
  void theFindingsTaskIsCleanWhenNothingWasFound() throws Exception {
    Fixture fixture =
        fixture("")
            .file("src/main/java/app/Calc.java", CALC)
            .file("src/test/java/app/CalcTest.java", CALC_TEST);

    BuildResult result = fixture.build("stlCheck");

    assertThat(outcome(result, FINDINGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture)).isEmpty();
    assertThat(Files.readString(dir.resolve(FILE))).contains("\"findings\":[]");
  }
}
