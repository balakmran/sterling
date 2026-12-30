package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static dev.balakmran.sterling.Samples.CALC;
import static dev.balakmran.sterling.Samples.CALC_TEST;
import static dev.balakmran.sterling.Samples.JUNIT_BUILD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** stlCov measuring only the lines changed since a git reference. */
class NewCodeCoverageTest {
  private static final String COV = ":stlCov";
  private static final String NEW_CODE = ":stlCovNewCode";
  private static final String VERIFY = ":jacocoTestCoverageVerification";
  private static final String CALC_PATH = "src/main/java/app/Calc.java";
  private static final String TEST_PATH = "src/test/java/app/CalcTest.java";

  // Nothing tests Legacy, so the project as a whole is far below 80%.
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

        public int c() {
          return 3;
        }

        public int d() {
          return 4;
        }
      }
      """;

  private static final String CALC_WITH_TWICE =
      CALC.replace(
          "    return x;\n  }\n",
          """
              return x;
            }

            public int twice(int x) {
              return 2 * x;
            }
          """);

  private static final String CALC_WITH_UNTESTED =
      CALC.replace(
          "    return x;\n  }\n",
          """
              return x;
            }

            public int triple(int x) {
              return 3 * x;
            }
          """);

  private static final String TEST_COVERING_TWICE =
      CALC_TEST.replace(
          "    assertEquals(1, new Calc().abs(1));\n",
          "    assertEquals(1, new Calc().abs(1));\n    assertEquals(4, new Calc().twice(2));\n");

  // A branch taken one way only: the if line misses half its branches.
  private static final String CALC_WITH_HALF_BRANCH =
      CALC.replace(
          "    return x;\n  }\n",
          """
              return x;
            }

            public int sign(int x) {
              if (x > 0) {
                return 1;
              }
              return 0;
            }
          """);

  private static final String TEST_COVERING_POSITIVE_SIGN =
      CALC_TEST.replace(
          "    assertEquals(1, new Calc().abs(1));\n",
          "    assertEquals(1, new Calc().abs(1));\n    assertEquals(1, new Calc().sign(5));\n");

  @TempDir Path dir;

  // A project with covered Calc and untested Legacy on main, and a feature branch from it. The
  // repository is the test directory; the project is in subdirectory, or in the repository's root.
  private Fixture project(String subdirectory, String sterling, GitRepo repo) {
    String prefix = subdirectory.isEmpty() ? "" : subdirectory + "/";
    Fixture fixture =
        new Fixture(dir.resolve(subdirectory)).file("build.gradle.kts", JUNIT_BUILD + sterling);
    repo.write(prefix + ".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\n")
        .write(prefix + "settings.gradle.kts", fixture.read("settings.gradle.kts"))
        .write(prefix + "build.gradle.kts", fixture.read("build.gradle.kts"))
        .write(prefix + CALC_PATH, CALC)
        .write(prefix + "src/main/java/app/Legacy.java", LEGACY)
        .write(prefix + TEST_PATH, CALC_TEST)
        .commitAll("base")
        .branch("feature");
    return fixture
        .file(CALC_PATH, CALC)
        .file("src/main/java/app/Legacy.java", LEGACY)
        .file(TEST_PATH, CALC_TEST);
  }

  private Fixture project(String sterling, GitRepo repo) {
    return project("", sterling, repo);
  }

  private static int lineOf(String source, String text) {
    int index = source.indexOf(text);
    assertThat(index).describedAs(text).isGreaterThanOrEqualTo(0);
    return (int) source.substring(0, index).chars().filter(c -> c == '\n').count() + 1;
  }

  private static final String FROM_MAIN = "sterling { coverage { newCodeFrom = \"main\" } }\n";

  @Test
  void coveredNewCodePassesThoughTheProjectIsBelowTheThreshold() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      repo.write(CALC_PATH, CALC_WITH_TWICE)
          .write(TEST_PATH, TEST_COVERING_TWICE)
          .commitAll("add twice");
      fixture.file(CALC_PATH, CALC_WITH_TWICE).file(TEST_PATH, TEST_COVERING_TWICE);

      BuildResult result = fixture.build("stlCov");

      assertThat(outcome(result, COV)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(result, VERIFY)).isNull();
      assertThat(result.getOutput())
          .containsPattern(
              "New code since main \\(merge base [0-9a-f]{7}\\): instruction 100\\.0%.*, no branches");
    }
  }

  @Test
  void withoutAReferenceTheWholeProjectIsMeasuredAndFails() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("", repo);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, VERIFY)).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(result, NEW_CODE)).isNull();
    }
  }

  @Test
  void anUncoveredNewMethodFailsAndNamesItsLines() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      repo.write(CALC_PATH, CALC_WITH_UNTESTED).commitAll("add triple");
      fixture.file(CALC_PATH, CALC_WITH_UNTESTED);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(result, VERIFY)).isNull();
      assertThat(result.getOutput())
          .contains("New code since main")
          .contains("is below the thresholds:")
          .contains(
              CALC_PATH
                  + ":"
                  + lineOf(CALC_WITH_UNTESTED, "return 3 * x")
                  + " [JaCoCo:INSTRUCTION] new line not covered");
      assertThat(fixture.read("build/sterling/findings.json"))
          .contains("\"tool\":\"JaCoCo\"", "\"newCode\":true")
          .doesNotContain("\"newCode\":false");
    }
  }

  @Test
  void formattingInTheSameBuildDoesntHideAnUncoveredLine() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      // Formatted, the blank lines are gone, so the report's lines aren't the source's any more.
      String unformatted =
          CALC_WITH_UNTESTED.replace("  public int triple", "\n".repeat(8) + "  public int triple");
      fixture.file(CALC_PATH, unformatted);

      BuildResult result = fixture.buildAndFail("stlFmt", "stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput())
          .contains(
              CALC_PATH + ":" + lineOf(unformatted, "return 3 * x") + " [JaCoCo:INSTRUCTION]");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"stlCheck", "build"})
  void formattingAndTheWholeGateRunInOneBuild(String gate) {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("", repo);
      fixture
          .file(CALC_PATH, CALC_WITH_TWICE.replace("public int twice", "public   int   twice"))
          .file(TEST_PATH, TEST_COVERING_TWICE);

      BuildResult result = fixture.build("stlFmt", gate, "-Psterling.newCodeFrom=main");

      // The gates read the lines git sees before formatting moves them; the check comes last.
      assertThat(result.getTasks())
          .extracting(BuildTask::getPath)
          .containsSubsequence(
              NEW_CODE, ":stlFindings", ":spotlessJavaApply", ":spotlessJavaCheck", ":stlCheck");
      assertThat(fixture.read(CALC_PATH)).isEqualTo(CALC_WITH_TWICE);
    }
  }

  @Test
  void aBrokenRepositoryWithoutSourcesFailsNoGate() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("", repo);
      // As a linked worktree is once its main repository has moved.
      fixture.file("worktrees/other/.git", "gitdir: /nowhere/.git/worktrees/other\n");

      BuildResult result = fixture.build("stlCheck", "-Psterling.newCodeFrom=main");

      for (String gate : List.of(NEW_CODE, ":stlLintNewCode", ":stlBugsNewCode")) {
        assertThat(outcome(result, gate)).isEqualTo(TaskOutcome.SUCCESS);
      }
    }
  }

  @Test
  void aBranchTakenOneWayFailsOnBranchesAlone() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project("sterling { coverage { instruction = 0; newCodeFrom = \"main\" } }\n", repo);
      repo.write(CALC_PATH, CALC_WITH_HALF_BRANCH)
          .write(TEST_PATH, TEST_COVERING_POSITIVE_SIGN)
          .commitAll("add sign");
      fixture.file(CALC_PATH, CALC_WITH_HALF_BRANCH).file(TEST_PATH, TEST_COVERING_POSITIVE_SIGN);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(result.getOutput())
          .contains(
              CALC_PATH
                  + ":"
                  + lineOf(CALC_WITH_HALF_BRANCH, "if (x > 0)")
                  + " [JaCoCo:BRANCH] new line: 1 of 2 branches missed")
          .doesNotContain("[JaCoCo:INSTRUCTION]");
    }
  }

  @Test
  void anUncommittedEditAndAnUntrackedFileCount() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      fixture.file(CALC_PATH, CALC_WITH_UNTESTED);

      BuildResult edited = fixture.buildAndFail("stlCov");

      assertThat(edited.getOutput()).contains(CALC_PATH + ":");

      fixture.file(CALC_PATH, CALC);
      fixture.file(
          "src/main/java/app/Extra.java",
          "package app;\n\npublic class Extra {\n  public int one() {\n    return 1;\n  }\n}\n");

      BuildResult untracked = fixture.buildAndFail("stlCov");

      assertThat(untracked.getOutput()).contains("src/main/java/app/Extra.java:");
    }
  }

  @Test
  void aChangeWithNoLineOfCodePasses() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      String commented =
          CALC.replace("public class Calc", "// Absolute values.\npublic class Calc");
      repo.write(CALC_PATH, commented).commitAll("comment");
      fixture.file(CALC_PATH, commented);

      BuildResult result = fixture.build("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(result.getOutput()).contains("no changed lines with code");
    }
  }

  @Test
  void aChangeToAnExcludedClassIsNotMeasured() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              "sterling { coverage { newCodeFrom = \"main\"; excludes.add(\"app/Legacy*\") } }\n",
              repo);
      String more =
          LEGACY.replace(
              "  public int d()", "  public int e() {\n    return 5;\n  }\n\n  public int d()");
      repo.write("src/main/java/app/Legacy.java", more).commitAll("more legacy");
      fixture.file("src/main/java/app/Legacy.java", more);

      BuildResult result = fixture.build("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(result.getOutput()).contains("no changed lines with code");
    }
  }

  @Test
  void changedSourcesWithNoCoverageReportFailInsteadOfPassing() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      repo.write(CALC_PATH, CALC_WITH_UNTESTED).commitAll("add triple");
      fixture.file(CALC_PATH, CALC_WITH_UNTESTED);

      // With the tests excluded, JaCoCo writes no report.
      BuildResult result = fixture.buildAndFail("stlCov", "-x", "test");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput())
          .contains(
              "There is no coverage report, so the lines changed since main can't be measured");
    }
  }

  @Test
  void noCoverageReportPassesWhenBothThresholdsAreZero() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              "sterling { coverage { newCodeFrom = \"main\"; instruction = 0; branch = 0 } }\n",
              repo);
      repo.write(CALC_PATH, CALC_WITH_UNTESTED).commitAll("add triple");
      fixture.file(CALC_PATH, CALC_WITH_UNTESTED);

      BuildResult result = fixture.build("stlCov", "-x", "test");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(result.getOutput()).contains("no coverage report, and both thresholds are 0");
    }
  }

  @Test
  void excludingTheTestsIsFineWhenNoSourceChanged() {
    try (GitRepo repo = new GitRepo(dir)) {
      BuildResult result = project(FROM_MAIN, repo).build("stlCov", "-x", "test");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(result.getOutput()).contains("no changed lines with code");
    }
  }

  @Test
  void deletingEveryTestFailsThoughNoSourceChanged() throws IOException {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      assertThat(outcome(fixture.build("stlCov"), NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);

      Files.delete(dir.resolve(TEST_PATH));
      BuildResult result = fixture.buildAndFail("stlCheck", "--continue");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput())
          .contains("No test ran with coverage.")
          .contains("sterling { coverage { enabled = false } }");
    }
  }

  @Test
  void codeWithoutTestsPassesWhenBothThresholdsAreZero() throws IOException {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              "sterling { coverage { newCodeFrom = \"main\"; instruction = 0; branch = 0 } }\n",
              repo);
      Files.delete(dir.resolve(TEST_PATH));

      assertThat(outcome(fixture.build("stlCov"), NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
    }
  }

  @Test
  void aReferenceGitCantFindFailsNamingTheSetting() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("sterling { coverage { newCodeFrom = \"origin/mian\" } }\n", repo);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput())
          .contains("sterling.coverage.newCodeFrom is origin/mian, which git can't find")
          .contains("To check the whole project instead, leave it unset.");
    }
  }

  @Test
  void aProjectOutsideAGitWorkTreeFails() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                JUNIT_BUILD + "sterling { coverage { newCodeFrom = \"main\" } }\n")
            .file(CALC_PATH, CALC)
            .file(TEST_PATH, CALC_TEST);

    BuildResult result = fixture.buildAndFail("stlCov");

    assertThat(result.getOutput()).contains("needs a git work tree");
  }

  @Test
  void aProjectBelowTheWorkTreeRootPrintsPathsRelativeToItself() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("service", FROM_MAIN, repo);
      repo.write("service/" + CALC_PATH, CALC_WITH_UNTESTED).commitAll("add triple");
      fixture.file(CALC_PATH, CALC_WITH_UNTESTED);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(result.getOutput()).contains("\n" + CALC_PATH + ":");
    }
  }

  @Test
  void theReferenceComesFromTheScriptThenThePropertyNeverTheRatchet() {
    try (GitRepo repo = new GitRepo(dir)) {
      String ratchet = "sterling { format { ratchetFrom = \"ratchet-ref\" } }\n";
      Fixture fixture = project(ratchet, repo);

      assertThat(fixture.build("-q", "stlInfo", "--json").getOutput())
          .contains("\"ratchetFrom\":\"ratchet-ref\"")
          .contains("\"newCodeFrom\":null");
      assertThat(
              fixture
                  .build("-q", "stlInfo", "--json", "-Psterling.coverage.newCodeFrom=from-property")
                  .getOutput())
          .contains("\"newCodeFrom\":\"from-property\"");

      fixture.file(
          "build.gradle.kts",
          fixture.read("build.gradle.kts")
              + "sterling { coverage { newCodeFrom = \"from-script\" } }\n");

      assertThat(
              fixture
                  .build("-q", "stlInfo", "--json", "-Psterling.coverage.newCodeFrom=from-property")
                  .getOutput())
          .contains("\"newCodeFrom\":\"from-script\"");
    }
  }

  @Test
  void aFormatRatchetAloneLeavesTheThresholdsOnTheWholeProject() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("sterling { format { ratchetFrom = \"main\" } }\n", repo);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, VERIFY)).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(result, NEW_CODE)).isNull();
    }
  }

  @Test
  void settingNullFallsBackToTheProperty() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("sterling { coverage { newCodeFrom = null } }\n", repo);

      assertThat(
              fixture
                  .build("-q", "stlInfo", "--json", "-Psterling.coverage.newCodeFrom=main")
                  .getOutput())
          .contains("\"newCodeFrom\":\"main\"");
    }
  }

  @Test
  void removingTheConventionIgnoresTheProperty() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("sterling { coverage { newCodeFrom.convention(null) } }\n", repo);

      assertThat(
              fixture
                  .build("-q", "stlInfo", "--json", "-Psterling.coverage.newCodeFrom=main")
                  .getOutput())
          .contains("\"newCodeFrom\":null");
    }
  }

  @Test
  void removingTheConventionWorksInTheGroovyDsl() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "build.gradle",
                """
                plugins {
                    id 'java'
                    id 'dev.balakmran.sterling'
                }

                sterling {
                    coverage { newCodeFrom.convention(null) }
                }
                """);

    assertThat(
            fixture
                .build("-q", "stlInfo", "--json", "-Psterling.coverage.newCodeFrom=main")
                .getOutput())
        .contains("\"newCodeFrom\":null");
  }

  // CalcTest as two tests, one per sign, so deleting one leaves half the tests.
  private static final String CALC_TESTS_BY_SIGN =
      """
      package app;

      import static org.junit.jupiter.api.Assertions.assertEquals;

      import org.junit.jupiter.api.Test;

      class CalcTest {
        @Test
        void negative() {
          assertEquals(1, new Calc().abs(-1));
        }

        @Test
        void positive() {
          assertEquals(1, new Calc().abs(1));
        }
      }
      """;

  @Test
  void deletingHalfTheTestsFailsTheInstructionFloorThoughNoSourceChanged() {
    try (GitRepo repo = new GitRepo(dir)) {
      // Calc and Legacy hold 21 instructions: 10 are covered with both tests, 7 with one.
      Fixture fixture =
          project("sterling { coverage { newCodeFrom = \"main\"; instructionFloor = 40 } }\n", repo)
              .file(TEST_PATH, CALC_TESTS_BY_SIGN);

      BuildResult both = fixture.build("stlCov");

      assertThat(outcome(both, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(both.getOutput())
          .contains("Whole project: instruction 47.6% (10 of 21; meets floor 40%)");

      fixture.file(
          TEST_PATH,
          CALC_TESTS_BY_SIGN.replace(
              """
                @Test
                void negative() {
                  assertEquals(1, new Calc().abs(-1));
                }

              """,
              ""));
      BuildResult half = fixture.buildAndFail("stlCov");

      assertThat(outcome(half, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(half.getOutput())
          .contains("no changed lines with code")
          .contains("Whole project: instruction 33.3% (7 of 21; below floor 40%)")
          .contains(
              "The whole project's instruction coverage, 33.3%, is below"
                  + " coverage.instructionFloor, 40%.");
      assertThat(fixture.read("build/sterling/findings.json"))
          .contains("\"tool\":\"JaCoCo\"", "\"newCode\":false")
          .doesNotContain("\"newCode\":true");
    }
  }

  @Test
  void newCodeAndTheFloorBelowTogetherFailWithBothReasons() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              "sterling { coverage { newCodeFrom = \"main\"; instructionFloor = 60 } }\n", repo);
      repo.write(CALC_PATH, CALC_WITH_UNTESTED).commitAll("add triple");
      fixture.file(CALC_PATH, CALC_WITH_UNTESTED);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput())
          .contains(CALC_PATH + ":" + lineOf(CALC_WITH_UNTESTED, "return 3 * x"))
          .containsPattern(
              "Whole project: instruction [0-9.]+% \\([0-9]+ of [0-9]+; below floor 60%\\)")
          .containsPattern(
              "is below the thresholds\\. The lines are listed above\\. The whole project's"
                  + " instruction coverage, [0-9.]+%, is below coverage\\.instructionFloor, 60%\\.");
    }
  }

  @Test
  void codeWithoutTestsAndOnlyAFloorFailsSayingNoTestRan() throws IOException {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              "sterling { coverage { newCodeFrom = \"main\"; instruction = 0; branch = 0;"
                  + " instructionFloor = 50 } }\n",
              repo);
      Files.delete(dir.resolve(TEST_PATH));

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput()).contains("No test ran with coverage.");
      assertThat(fixture.read("build/sterling/findings.json")).contains("\"newCode\":false");
    }
  }

  @Test
  void anInstructionFloorOutside0To100FailsWithoutNewCodeFrom() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("sterling { coverage { instructionFloor = 101 } }\n", repo);

      BuildResult result = fixture.buildAndFail("stlCov");

      assertThat(result.getOutput())
          .contains("sterling.coverage.instructionFloor must be between 0 and 100 (was 101).");
    }
  }

  @Test
  void theInstructionFloorDoesNothingWithoutNewCodeFrom() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              "sterling { coverage { instruction = 0; branch = 0; instructionFloor = 100 } }\n",
              repo);

      BuildResult result = fixture.build("stlCov");

      assertThat(outcome(result, VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(result, NEW_CODE)).isNull();
    }
  }

  @Test
  void stlInfoShowsTheInstructionFloor() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              "sterling { coverage { newCodeFrom = \"main\"; instructionFloor = 60 } }\n", repo);

      assertThat(fixture.build("-q", "stlInfo").getOutput())
          .contains("; new code since main, whole project instruction >= 60%");
      assertThat(fixture.build("-q", "stlInfo", "--json").getOutput())
          .contains("\"newCodeFrom\":\"main\",\"instructionFloor\":60");
    }
  }

  @Test
  void anEmptyReferenceFailsNamingTheSetting() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project("sterling { coverage { newCodeFrom = \"\" } }\n", repo);

      BuildResult result = fixture.buildAndFail("stlInfo");

      assertThat(result.getOutput())
          .contains("sterling.coverage.newCodeFrom must not be empty. Leave it unset");
    }
  }

  @Test
  void coverageOffSkipsTheNewCodeCheck() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project("sterling { coverage { enabled = false; newCodeFrom = \"main\" } }\n", repo);

      BuildResult result = fixture.build("stlCov");

      assertThat(outcome(result, NEW_CODE)).isNull();
      assertThat(dir.resolve("build/jacoco/test.exec")).doesNotExist();
    }
  }

  @Test
  void aNewCommitReusesTheConfigurationCacheAndFailsOnItsLines() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);
      repo.write(CALC_PATH, CALC_WITH_TWICE)
          .write(TEST_PATH, TEST_COVERING_TWICE)
          .commitAll("add twice");
      fixture.file(CALC_PATH, CALC_WITH_TWICE).file(TEST_PATH, TEST_COVERING_TWICE);
      assertThat(outcome(fixture.build("stlCov"), NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);

      repo.write(CALC_PATH, CALC_WITH_UNTESTED).commitAll("swap for triple");
      fixture.file(CALC_PATH, CALC_WITH_UNTESTED).file(TEST_PATH, CALC_TEST);
      BuildResult second = fixture.buildAndFail("stlCov");

      assertThat(second.getOutput()).contains("Reusing configuration cache.");
      assertThat(outcome(second, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
    }
  }

  @Test
  void stlInfoShowsTheReferenceInTextAndJson() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(FROM_MAIN, repo);

      assertThat(fixture.build("-q", "stlInfo").getOutput()).contains("; new code since main");
      assertThat(fixture.build("-q", "stlInfo", "--json").getOutput())
          .contains("\"newCodeFrom\":\"main\"");
    }
  }

  // Modules a and b, each with covered Calc code on main; a feature branch adds an untested
  // method to a only.
  private Fixture twoModulesWithAChangeInA(GitRepo repo) {
    String module = JUNIT_BUILD + "sterling { coverage { newCodeFrom = \"main\" } }\n";
    Fixture fixture =
        new Fixture(dir)
            .file("settings.gradle.kts", "rootProject.name = \"consumer\"\ninclude(\"a\", \"b\")\n")
            .file("a/build.gradle.kts", module)
            .file("b/build.gradle.kts", module);
    for (String name : new String[] {"a", "b"}) {
      fixture.file(name + "/" + CALC_PATH, CALC).file(name + "/" + TEST_PATH, CALC_TEST);
      repo.write(name + "/build.gradle.kts", module)
          .write(name + "/" + CALC_PATH, CALC)
          .write(name + "/" + TEST_PATH, CALC_TEST);
    }
    repo.write(".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\n")
        .write("settings.gradle.kts", fixture.read("settings.gradle.kts"))
        .commitAll("base")
        .branch("feature")
        .write("a/" + CALC_PATH, CALC_WITH_UNTESTED)
        .commitAll("add triple to a");
    return fixture.file("a/" + CALC_PATH, CALC_WITH_UNTESTED);
  }

  @Test
  void eachModuleMeasuresItsOwnChangedLines() {
    try (GitRepo repo = new GitRepo(dir)) {
      BuildResult result = twoModulesWithAChangeInA(repo).buildAndFail("stlCov", "--continue");

      assertThat(outcome(result, ":a:stlCovNewCode")).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(result, ":b:stlCovNewCode")).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(result.getOutput())
          .contains("a/" + CALC_PATH + ":")
          .contains("no changed lines with code");
    }
  }

  @Test
  void newCodeCoverageWorksWithIsolatedProjects() {
    assumeTrue(Fixture.supportsIsolatedProjects(), "Isolated Projects is experimental before 9.7");
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = twoModulesWithAChangeInA(repo);

      BuildResult result = fixture.buildIsolatedAndFail("stlCov", "--continue");

      assertThat(outcome(result, ":a:stlCovNewCode")).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(result, ":b:stlCovNewCode")).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(result.getOutput())
          .contains("a/" + CALC_PATH + ":")
          .doesNotContain("Configuration cache problems found");
    }
  }
}
