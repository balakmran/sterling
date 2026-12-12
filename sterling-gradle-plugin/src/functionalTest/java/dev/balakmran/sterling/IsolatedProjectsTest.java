package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A multi-module build with Isolated Projects on. Gradle fails it on the first violation, so a
 * module reading another's state would fail these builds.
 */
class IsolatedProjectsTest {
  private static final String MODULE =
      """
      plugins {
          java
          id("dev.balakmran.sterling")
      }

      repositories { mavenCentral() }

      testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }

      """;

  // abs(5) alone covers half of Calc's instructions and branches.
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

  private static final String FULL_TEST =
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

  private static final String HALF_TEST =
      """
      package app;

      import static org.junit.jupiter.api.Assertions.assertEquals;

      import org.junit.jupiter.api.Test;

      class CalcTest {
        @Test
        void abs() {
          assertEquals(5, new Calc().abs(5));
        }
      }
      """;

  // Dereferences a value that is always null: a SpotBugs finding.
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

  // Old.gone() is deprecated for removal, so calling it is a javac [removal] warning on line 5.
  private static final String OLD =
      """
      package app;

      public class Old {
        @Deprecated(forRemoval = true)
        public static void gone() {}
      }
      """;

  private static final String USE =
      """
      package app;

      public class Use {
        public void call() {
          Old.gone();
        }
      }
      """;

  @TempDir Path dir;

  @BeforeEach
  void onlyWhereIsolatedProjectsIsIncubating() {
    assumeTrue(Fixture.supportsIsolatedProjects(), "Isolated Projects is experimental before 9.7");
  }

  // clean is covered and finding-free; weak has a SpotBugs finding and half-covered code.
  private Fixture twoModules(String cleanSettings) {
    return new Fixture(dir)
        .file(
            "settings.gradle.kts",
            """
            rootProject.name = "consumer"
            include("clean", "weak")
            """)
        .file("clean/build.gradle.kts", MODULE + cleanSettings)
        .file("clean/src/main/java/app/Calc.java", CALC)
        .file("clean/src/test/java/app/CalcTest.java", FULL_TEST)
        .file("weak/build.gradle.kts", MODULE)
        .file("weak/src/main/java/app/Calc.java", CALC)
        .file("weak/src/main/java/app/Bad.java", BAD)
        .file("weak/src/test/java/app/CalcTest.java", HALF_TEST);
  }

  @Test
  void theGateRunsInEveryModuleAndTheConfigurationCacheIsReused() {
    Fixture fixture = twoModules("");

    BuildResult first = fixture.buildIsolated(":clean:stlCheck", "stlInfo");
    BuildResult second = fixture.buildIsolated(":clean:stlCheck", "stlInfo");

    assertThat(outcome(first, ":clean:stlCheck")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(first, ":weak:stlInfo")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(second.getOutput()).contains("Reusing configuration cache.");
  }

  @Test
  void coverageAndSpotbugsFailuresAreReportedFromTheRootProject() throws IOException {
    BuildResult result =
        twoModules("").buildIsolatedAndFail(":weak:stlCov", ":weak:stlBugs", "--continue");

    assertThat(outcome(result, ":weak:jacocoTestCoverageVerification"))
        .isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, ":weak:spotbugsMain")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput())
        .contains("weak/src/main/java/app/Calc.java [JaCoCo:")
        .contains("weak/src/main/java/app/Bad.java:6 [SpotBugs:")
        .doesNotContain("Configuration cache problems found");
    // The console's paths are relative to the root, the findings file's to the module.
    assertThat(
            FindingsTest.findings(
                Files.readString(dir.resolve("weak/build/sterling/findings.json"))))
        .anyMatch(row ->
            row.matches(
                "JaCoCo INSTRUCTION error src/main/java/app/Calc\\.java:null"
                    + " :weak:jacocoTestCoverageVerification"))
        .anyMatch(row ->
            row.matches(
                "SpotBugs [A-Z_]+ error src/main/java/app/Bad\\.java:6 :weak:spotbugsMain"));
  }

  @Test
  void eachModuleWritesItsOwnCompileFindingsAndTheCacheIsReused() throws IOException {
    Fixture fixture =
        twoModules("")
            .file("weak/src/main/java/app/Old.java", OLD)
            .file("weak/src/main/java/app/Use.java", USE);

    fixture.buildIsolated("compileJava");
    BuildResult second = fixture.buildIsolated("compileJava");

    assertThat(second.getOutput()).contains("Reusing configuration cache.");
    assertThat(
            FindingsTest.findings(
                Files.readString(dir.resolve("weak/build/sterling/findings.json"))))
        .containsExactly("javac removal warning src/main/java/app/Use.java:5 :weak:compileJava");
    assertThat(
            FindingsTest.findings(
                Files.readString(dir.resolve("clean/build/sterling/findings.json"))))
        .isEmpty();
  }

  @Test
  void stlBugsBaselineWritesEachModulesBaseline() {
    Fixture fixture =
        twoModules("")
            .file(
                "weak/build.gradle.kts",
                MODULE
                    + "sterling { spotbugs { baselineFile = file(\"config/spotbugs/baseline.xml\") } }\n");

    BuildResult result = fixture.buildIsolated(":weak:stlBugsBaseline", ":weak:stlBugs");

    assertThat(outcome(result, ":weak:stlBugsBaseline")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":weak:spotbugsMain")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("weak/config/spotbugs/baseline.xml")).contains("<BugInstance ");
  }

  @Test
  void stlFixRunsInEveryModule() {
    BuildResult result = twoModules("").buildIsolated("stlFix");

    assertThat(outcome(result, ":clean:stlFix")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":weak:stlFix")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void coverageSettingsInOneModuleDoNotReachTheOther() {
    Fixture fixture = twoModules("sterling { coverage { enabled = false } }\n");

    fixture.buildIsolated("test");

    assertThat(dir.resolve("clean/build/jacoco/test.exec")).doesNotExist();
    assertThat(dir.resolve("weak/build/jacoco/test.exec")).exists();
  }
}
