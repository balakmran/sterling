package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Coverage from tests in the modules named in sterlingTestedBy. */
class TestedByTest {
  private static final String CORE_VERIFY = ":core:jacocoTestCoverageVerification";
  private static final String TESTED_BY_IT =
      "dependencies { sterlingTestedBy(project(\":it\")) }\n";

  private static final String MODULE =
      """
      plugins {
          java
          id("dev.balakmran.sterling")
      }

      repositories { mavenCentral() }

      testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }

      """;

  private static final String USES_CORE =
      "dependencies { testImplementation(project(\":core\")) }\n";

  private static final String INTEGRATION_SUITE =
      """
      testing {
          suites {
              register<JvmTestSuite>("integrationTest") {
                  useJUnitJupiter()
                  dependencies { implementation(project(":core")) }
              }
          }
      }

      """;

  // Each of NEGATIVE and POSITIVE covers half of the branches.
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

  private static final String NEGATIVE = "assertEquals(1, new Calc().abs(-1));";
  private static final String POSITIVE = "assertEquals(1, new Calc().abs(1));";

  @TempDir Path dir;

  private static String test(String name, String... assertions) {
    return """
    package app;

    import static org.junit.jupiter.api.Assertions.assertEquals;

    import org.junit.jupiter.api.Test;

    class %s {
      @Test
      void abs() {
        %s
      }
    }
    """
        .formatted(name, String.join("\n    ", assertions));
  }

  // core has code and no tests; it depends on core and has no code.
  private Fixture modules(String core, String it) {
    return new Fixture(dir)
        .file(
            "settings.gradle.kts",
            """
            rootProject.name = "consumer"
            include("core", "it")
            """)
        .file("core/build.gradle.kts", MODULE + core)
        .file("core/src/main/java/app/Calc.java", CALC)
        .file("it/build.gradle.kts", MODULE + it);
  }

  // The full setup: it's one test covers all of core.
  private Fixture testedByIt() {
    return modules(TESTED_BY_IT, USES_CORE)
        .file("it/src/test/java/app/CalcIT.java", test("CalcIT", NEGATIVE, POSITIVE));
  }

  @Test
  void testsInANamedModuleCoverThisOneAndTheConfigurationCacheIsReused() {
    Fixture fixture = testedByIt();

    BuildResult first = fixture.build(":core:stlCov");
    BuildResult second = fixture.build(":core:stlCov");

    assertThat(outcome(first, ":it:test")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(first, CORE_VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(second.getOutput()).contains("Reusing configuration cache.");
    assertThat(outcome(second, CORE_VERIFY)).isEqualTo(TaskOutcome.UP_TO_DATE);
  }

  @Test
  void halfCoveredByTheNamedModuleFails() {
    BuildResult result =
        modules(TESTED_BY_IT, USES_CORE)
            .file("it/src/test/java/app/CalcIT.java", test("CalcIT", POSITIVE))
            .buildAndFail(":core:stlCov");

    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).doesNotContain("No test ran with coverage");
  }

  @Test
  void everySuiteOfTheNamedModuleCounts() {
    BuildResult result =
        modules(TESTED_BY_IT, USES_CORE + INTEGRATION_SUITE)
            .file("it/src/test/java/app/CalcTest.java", test("CalcTest", POSITIVE))
            .file("it/src/integrationTest/java/app/CalcIT.java", test("CalcIT", NEGATIVE))
            .build(":core:stlCov");

    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void testsInTheNamedModuleCountWhenTheyAreAllInAnotherSuite() {
    BuildResult result =
        modules(TESTED_BY_IT, INTEGRATION_SUITE)
            .file("it/src/integrationTest/java/app/CalcIT.java", test("CalcIT", NEGATIVE, POSITIVE))
            .build(":core:stlCov");

    assertThat(outcome(result, ":it:test")).isEqualTo(TaskOutcome.NO_SOURCE);
    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void theModulesOwnTestsCountToo() {
    BuildResult result =
        modules(TESTED_BY_IT, USES_CORE)
            .file("core/src/test/java/app/CalcTest.java", test("CalcTest", POSITIVE))
            .file("it/src/test/java/app/CalcIT.java", test("CalcIT", NEGATIVE))
            .build(":core:stlCov");

    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void dataLeftInAModuleWithCoverageOffDoesNotCount() {
    Fixture fixture = testedByIt();
    fixture.build(":core:stlCov");

    fixture.file(
        "it/build.gradle.kts", MODULE + USES_CORE + "sterling { coverage { enabled = false } }\n");
    BuildResult result = fixture.buildAndFail(":core:stlCov");

    assertThat(dir.resolve("it/build/jacoco/test.exec")).exists();
    assertThat(outcome(result, ":it:test")).isNull();
    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput())
        .contains("No test ran with coverage.")
        .contains("sterlingTestedBy(project(");
  }

  @Test
  void newCodeIsCoveredByTheNamedModule() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = testedByIt();
      fixture.file(
          "core/build.gradle.kts",
          MODULE + TESTED_BY_IT + "sterling { coverage { newCodeFrom = \"main\" } }\n");
      repo.write(".gitignore", "build/\n.gradle/\n").commitAll("base").branch("feature");
      String twice = CALC.replace("    return x;\n", "    return 2 * x / 2;\n");
      fixture.file("core/src/main/java/app/Calc.java", twice);

      assertThat(outcome(fixture.build(":core:stlCov"), ":core:stlCovNewCode"))
          .isEqualTo(TaskOutcome.SUCCESS);

      fixture.file("it/src/test/java/app/CalcIT.java", test("CalcIT", NEGATIVE));
      BuildResult uncovered = fixture.buildAndFail(":core:stlCov");

      assertThat(outcome(uncovered, ":core:stlCovNewCode")).isEqualTo(TaskOutcome.FAILED);
      assertThat(uncovered.getOutput()).contains("core/src/main/java/app/Calc.java:8");
    }
  }

  @Test
  void dataCrossesModulesUnderIsolatedProjects() {
    assumeTrue(Fixture.supportsIsolatedProjects(), "Isolated Projects is experimental before 9.7");
    Fixture fixture = testedByIt();

    BuildResult first = fixture.buildIsolated(":core:stlCov", "stlInfo");
    BuildResult second = fixture.buildIsolated(":core:stlCov", "stlInfo");

    assertThat(outcome(first, CORE_VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(second.getOutput()).contains("Reusing configuration cache.");
  }

  @Test
  void namingAModuleWithoutSterlingFailsSayingSo() {
    Fixture fixture = modules(TESTED_BY_IT, "");
    for (String script : new String[] {"plugins { java }\n", ""}) {
      BuildResult result = fixture.file("it/build.gradle.kts", script).buildAndFail(":core:stlCov");

      assertThat(outcome(result, ":core:stlCovTestedBy")).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput())
          .contains("sterlingTestedBy names :it, which has no coverage data to share.")
          .contains("dev.balakmran.sterling");
    }
  }

  @Test
  void namingTwoModulesWithoutSterlingListsBoth() {
    BuildResult result =
        modules(TESTED_BY_IT + "dependencies { sterlingTestedBy(project(\":e2e\")) }\n", "")
            .file(
                "settings.gradle.kts",
                "rootProject.name = \"consumer\"\ninclude(\"core\", \"it\", \"e2e\")\n")
            .file("it/build.gradle.kts", "plugins { java }\n")
            .file("e2e/build.gradle.kts", "plugins { java }\n")
            .buildAndFail(":core:stlCov");

    assertThat(result.getOutput())
        .contains("sterlingTestedBy names :e2e, :it, which have no coverage data to share.");
  }

  @Test
  void onlyDirectlyNamedModulesCount() {
    BuildResult result =
        modules(TESTED_BY_IT, USES_CORE + "dependencies { sterlingTestedBy(project(\":e2e\")) }\n")
            .file(
                "settings.gradle.kts",
                "rootProject.name = \"consumer\"\ninclude(\"core\", \"it\", \"e2e\")\n")
            .file("e2e/build.gradle.kts", MODULE + USES_CORE)
            .file("e2e/src/test/java/app/CalcIT.java", test("CalcIT", NEGATIVE, POSITIVE))
            .buildAndFail(":core:stlCov");

    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, ":e2e:test")).isNull();
  }

  @Test
  void runningThisModulesTestsOrAssemblingDoesNotRunTheOthers() {
    BuildResult result = testedByIt().build(":core:test", "assemble");

    assertThat(outcome(result, ":core:test")).isEqualTo(TaskOutcome.NO_SOURCE);
    assertThat(outcome(result, ":it:test")).isNull();
  }

  @Test
  void runningThisModulesTestsDoesNotResolveTheNamedModules() {
    Fixture fixture = testedByIt();
    fixture.file(
        "core/build.gradle.kts",
        MODULE
            + TESTED_BY_IT
            + "configurations.named(\"sterlingTestedByData\") {\n"
            + "    withDependencies { error(\"sterlingTestedBy was resolved\") }\n}\n");

    assertThat(outcome(fixture.build(":core:test"), ":core:test")).isEqualTo(TaskOutcome.NO_SOURCE);
    // The same script fails once the data is needed, so the check above means something.
    assertThat(fixture.buildAndFail(":core:stlCov").getOutput())
        .contains("sterlingTestedBy was resolved");
  }

  @Test
  void withCoverageOffTheNamedModulesTestsDoNotRun() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = testedByIt();
      fixture.file(
          "core/build.gradle.kts",
          MODULE
              + TESTED_BY_IT
              + "sterling { coverage { enabled = false; newCodeFrom = \"main\" } }\n");
      repo.write(".gitignore", "build/\n.gradle/\n").commitAll("base");

      for (String task : new String[] {CORE_VERIFY, ":core:stlCovNewCode"}) {
        BuildResult result = fixture.build(task);

        assertThat(outcome(result, ":it:test")).describedAs(task).isNull();
        assertThat(outcome(result, ":core:stlCovTestedBy")).describedAs(task).isNull();
      }
    }
  }

  @Test
  void testTasksInTheNamedModuleDecidesWhichTestsCount() {
    BuildResult result =
        modules(
                TESTED_BY_IT,
                USES_CORE
                    + INTEGRATION_SUITE
                    + "sterling { coverage { testTasks = setOf(\"test\") } }\n")
            .file("it/src/test/java/app/CalcTest.java", test("CalcTest", POSITIVE))
            .file("it/src/integrationTest/java/app/CalcIT.java", test("CalcIT", NEGATIVE))
            .buildAndFail(":core:stlCov");

    assertThat(outcome(result, ":it:test")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":it:integrationTest")).isNull();
    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.FAILED);
  }

  @Test
  void twoModulesCanTestEachOther() {
    String testsOther =
        """
        package %s;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class OtherTest {
          @Test
          void abs() {
            assertEquals(1, new %s.Calc().abs(-1));
            assertEquals(1, new %s.Calc().abs(1));
          }
        }
        """;
    BuildResult result =
        modules(
                TESTED_BY_IT + "dependencies { testImplementation(project(\":it\")) }\n",
                USES_CORE + "dependencies { sterlingTestedBy(project(\":core\")) }\n")
            .file("it/src/main/java/other/Calc.java", CALC.replace("package app", "package other"))
            .file(
                "core/src/test/java/t/OtherTest.java", testsOther.formatted("t", "other", "other"))
            .file("it/src/test/java/t/OtherTest.java", testsOther.formatted("t", "app", "app"))
            .build("stlCov");

    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":it:jacocoTestCoverageVerification"))
        .isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void twoNamedModulesWithATestSuiteEachBothCount() {
    BuildResult result =
        modules(TESTED_BY_IT + "dependencies { sterlingTestedBy(project(\":e2e\")) }\n", USES_CORE)
            .file(
                "settings.gradle.kts",
                "rootProject.name = \"consumer\"\ninclude(\"core\", \"it\", \"e2e\")\n")
            .file("it/src/test/java/app/CalcIT.java", test("CalcIT", POSITIVE))
            .file("e2e/build.gradle.kts", MODULE + USES_CORE)
            .file("e2e/src/test/java/app/CalcIT.java", test("CalcIT", NEGATIVE))
            .build(":core:stlCov");

    assertThat(outcome(result, CORE_VERIFY)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void excludingTheNamedModulesTestsSkipsTheCheckUnlessDataIsLeft() {
    Fixture fixture = testedByIt();

    BuildResult clean = fixture.build(":core:stlCov", "-x", ":it:test");
    assertThat(outcome(clean, ":it:test")).isNull();
    assertThat(outcome(clean, CORE_VERIFY)).isEqualTo(TaskOutcome.SKIPPED);

    fixture.build(":core:stlCov");
    fixture.file("core/src/main/java/app/Calc.java", CALC.replace("return -x", "return 0 - x"));
    BuildResult later = fixture.buildAndFail(":core:stlCov", "-x", ":it:test");
    assertThat(outcome(later, CORE_VERIFY)).isEqualTo(TaskOutcome.FAILED);
  }

  @Test
  void turningCoverageOffThereAfterExcludingItsTestsStillFails() {
    Fixture fixture = testedByIt();
    fixture.build(":core:stlCov", "-x", ":it:test");

    fixture.file(
        "it/build.gradle.kts", MODULE + USES_CORE + "sterling { coverage { enabled = false } }\n");

    assertThat(outcome(fixture.buildAndFail(":core:stlCov"), CORE_VERIFY))
        .isEqualTo(TaskOutcome.FAILED);
  }

  @Test
  void stlInfoNamesTheModulesWithoutRunningTheirTests() {
    Fixture fixture = testedByIt();

    BuildResult text = fixture.build(":core:stlInfo");

    assertThat(text.getOutput()).contains("; test; tested by :it)");
    assertThat(outcome(text, ":it:test")).isNull();
    assertThat(fixture.build("-q", ":core:stlInfo", "--json").getOutput())
        .contains("\"testedBy\":[\":it\"]");
  }

  @Test
  void removingTheDependencyRemovesItsData() {
    Fixture fixture = testedByIt();
    fixture.build(":core:stlCov");

    fixture.file("core/build.gradle.kts", MODULE);

    assertThat(outcome(fixture.buildAndFail(":core:stlCov"), CORE_VERIFY))
        .isEqualTo(TaskOutcome.FAILED);
  }
}
