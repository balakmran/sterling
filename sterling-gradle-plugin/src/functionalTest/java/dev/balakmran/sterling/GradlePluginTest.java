package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Gradle plugins written in Java: Error Prone's checks that reject Gradle's service injection are
 * off when {@code java-gradle-plugin} is applied, whichever plugin comes first, and a project can
 * still turn them back on.
 */
class GradlePluginTest {
  private static final String STERLING_FIRST =
      """
      plugins {
          id("dev.balakmran.sterling")
          `java-gradle-plugin`
      }
      """;

  private static final String GRADLE_PLUGIN_FIRST =
      """
      plugins {
          `java-gradle-plugin`
          id("dev.balakmran.sterling")
      }
      """;

  // Warnings fail too, so InjectOnConstructorOfAbstractClass, a warning, counts.
  private static final String WARNINGS_AS_ERRORS =
      """

      repositories { mavenCentral() }

      sterling { errorProne { warningsAsErrors = true } }
      """;

  /** A task type injected the way Gradle documents: an abstract getter, an abstract class. */
  private static final String TASK =
      """
      package app;

      import javax.inject.Inject;
      import org.gradle.api.DefaultTask;
      import org.gradle.api.model.ObjectFactory;
      import org.gradle.api.tasks.TaskAction;

      public abstract class Greet extends DefaultTask {
        @Inject
        public Greet() {}

        @Inject
        protected abstract ObjectFactory getObjects();

        @TaskAction
        public void greet() {
          getLogger().lifecycle("{}", getObjects());
        }
      }
      """;

  @TempDir Path dir;

  private Fixture project(String buildScript) {
    return new Fixture(dir)
        .file("build.gradle.kts", buildScript)
        .file("src/main/java/app/Greet.java", TASK);
  }

  @Test
  void injectionChecksAreOffWhenSterlingComesFirst() {
    BuildResult result = project(STERLING_FIRST + WARNINGS_AS_ERRORS).build("compileJava");

    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void injectionChecksAreOffWhenJavaGradlePluginComesFirst() {
    BuildResult result = project(GRADLE_PLUGIN_FIRST + WARNINGS_AS_ERRORS).build("compileJava");

    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void injectionChecksStayOnWithoutJavaGradlePlugin() {
    Fixture fixture =
        project(
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }

            dependencies { compileOnly(gradleApi()) }
            """
                + WARNINGS_AS_ERRORS);

    BuildResult result = fixture.buildAndFail("compileJava");

    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput())
        .contains("[JavaxInjectOnAbstractMethod]")
        .contains("[InjectOnConstructorOfAbstractClass]");
  }

  @Test
  void aProjectCanTurnAnInjectionCheckBackOn() {
    // java-gradle-plugin after sterling { }, so Sterling's reaction to it comes last.
    Fixture fixture =
        project(
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }
            """
                + WARNINGS_AS_ERRORS
                + """

                sterling { errorProne { error("JavaxInjectOnAbstractMethod") } }

                apply(plugin = "java-gradle-plugin")
                """);

    BuildResult result = fixture.buildAndFail("compileJava");

    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput())
        .contains("[JavaxInjectOnAbstractMethod]")
        .doesNotContain("[InjectOnConstructorOfAbstractClass]");
  }
}
