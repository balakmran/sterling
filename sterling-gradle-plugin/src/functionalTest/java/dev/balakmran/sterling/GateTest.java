package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static dev.balakmran.sterling.Samples.JUNIT_BUILD;
import static dev.balakmran.sterling.Samples.TWICE;
import static dev.balakmran.sterling.Samples.TWICE_TEST;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Whether {@code check}, and so {@code build}, runs the gate, following attachToCheck. */
class GateTest {
  @TempDir Path dir;

  private Fixture javaProject(String sterling) {
    return new Fixture(dir)
        .file("build.gradle.kts", JUNIT_BUILD + sterling)
        .file("src/main/java/app/Calc.java", TWICE)
        .file("src/test/java/app/CalcTest.java", TWICE_TEST);
  }

  private Fixture baseProject(String sterling) {
    return new Fixture(dir)
        .file(
            "build.gradle.kts",
            """
            import dev.balakmran.sterling.Profile

            plugins { id("dev.balakmran.sterling") }

            """
                + sterling);
  }

  @Test
  void byDefaultCheckRunsTheGateAndEveryEnabledTool() {
    BuildResult result = javaProject("").build("check");

    assertThat(outcome(result, ":stlCheck")).isNotNull();
    List.of(
            ":spotlessCheck",
            ":compileJava",
            ":compileTestJava",
            ":spotbugsMain",
            ":jacocoTestCoverageVerification")
        .forEach(task ->
            assertThat(outcome(result, task))
                .describedAs(task)
                .isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE));
  }

  @Test
  void lenientCheckSkipsTheGateButStlCheckStillRuns() {
    Fixture fixture = baseProject("sterling { profile = Profile.LENIENT }");

    assertThat(outcome(fixture.build("check"), ":stlCheck")).isNull();
    assertThat(outcome(fixture.build("stlCheck"), ":stlCheck")).isNotNull();
  }

  @Test
  void attachToCheckOffDetachesTheGateFromStandard() {
    BuildResult result = baseProject("sterling { attachToCheck = false }").build("check");

    assertThat(outcome(result, ":stlCheck")).isNull();
  }

  @Test
  void attachToCheckOnAttachesTheGateToLenient() {
    BuildResult result =
        baseProject("sterling {\n    profile = Profile.LENIENT\n    attachToCheck = true\n}\n")
            .build("check");

    assertThat(outcome(result, ":stlCheck")).isNotNull();
  }

  private static final String FAILING_TEST = TWICE_TEST.replace("assertEquals(4", "assertEquals(5");

  @Test
  void stlCheckFailsOnAFailingTestWithCoverageOff() {
    BuildResult result =
        javaProject("")
            .file("gradle.properties", "sterling.profile=lenient\n")
            .file("src/test/java/app/CalcTest.java", FAILING_TEST)
            .buildAndFail("stlCheck");

    assertThat(outcome(result, ":test")).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, ":jacocoTestCoverageVerification")).isNull();
    assertThat(dir.resolve("build/jacoco/test.exec")).doesNotExist();
  }

  @Test
  void withCoverageOffTestTasksStillNarrowsWhatStlCheckRuns() {
    BuildResult result =
        javaProject(
                """
                testing { suites { register<JvmTestSuite>("integrationTest") } }

                sterling { coverage { enabled = false; testTasks = setOf("test") } }
                """)
            .build("stlCheck");

    assertThat(outcome(result, ":test")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":integrationTest")).isNull();
  }
}
