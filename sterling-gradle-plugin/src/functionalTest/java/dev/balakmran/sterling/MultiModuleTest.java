package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Convention plugins that apply Sterling: a multi-module build's, and a company's. */
class MultiModuleTest {
  @TempDir Path dir;

  @Test
  void aConventionPluginGatesEveryModuleAndAModuleCanOverrideIt() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "settings.gradle.kts",
                """
                pluginManagement { includeBuild("build-logic") }
                rootProject.name = "consumer"
                include("a", "b")
                """)
            .file("build-logic/settings.gradle.kts", "rootProject.name = \"build-logic\"\n")
            .file("build-logic/build.gradle.kts", pluginBuildScript())
            .file(
                "build-logic/src/main/kotlin/java-conventions.gradle.kts",
                """
                plugins {
                    java
                    id("dev.balakmran.sterling")
                }

                repositories { mavenCentral() }
                """)
            .file("a/build.gradle.kts", "plugins { id(\"java-conventions\") }\n")
            .file(
                "b/build.gradle.kts",
                """
                plugins { id("java-conventions") }

                sterling { coverage { instruction = 50 } }
                """);

    BuildResult check = fixture.build("stlCheck");

    // Each module's gate ran from the root: its toolchain check executes, so it isn't up to date.
    assertThat(outcome(check, ":a:stlCheck")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(check, ":b:stlCheck")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.build("-q", ":a:stlInfo").getOutput())
        .contains("instruction >= 80%, branch >= 70%");
    assertThat(fixture.build("-q", ":b:stlInfo").getOutput())
        .contains("instruction >= 50%, branch >= 70%");
    // With -q, each module's block names its project.
    assertThat(fixture.build("-q", "stlInfo").getOutput())
        .contains("Project:              :a\n")
        .contains("Project:              :b\n");
  }

  // The platform teams page's company plugin, included as the page does to try an upgrade; nothing
  // here publishes version 1.0.0, so the build fails if --include-build doesn't replace it.
  @Test
  void aCompanyPluginSharesSettingsAndLocksTheOnesAServiceMayNotChange() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "java-conventions/settings.gradle.kts", "rootProject.name = \"java-conventions\"\n")
            .file("java-conventions/build.gradle.kts", pluginBuildScript())
            .file(
                "java-conventions/src/main/kotlin/com.example.java-conventions.gradle.kts",
                """
                plugins {
                    java
                    id("dev.balakmran.sterling")
                }

                sterling {
                    errorProne {
                        enabled = true
                        enabled.disallowChanges()
                    }
                    nullAway {
                        enabled = true
                        enabled.disallowChanges()
                    }
                    coverage { instruction = 70 }
                }
                """);
    String applied = "plugins { id(\"com.example.java-conventions\") version \"1.0.0\" }\n";
    String include = "--include-build=java-conventions";

    fixture.file("build.gradle.kts", applied);
    assertThat(fixture.build(include, "-q", "stlInfo").getOutput())
        .contains("instruction >= 70%, branch >= 70%");
    // The service still picks its profile, and the plugin's own value holds in it.
    assertThat(fixture.build(include, "-q", "stlInfo", "-Psterling.profile=strict").getOutput())
        .contains("Profile:              STRICT\n")
        .contains("instruction >= 70%, branch >= 85%");

    fixture.file("build.gradle.kts", applied + "sterling { coverage { instruction = 60 } }\n");
    assertThat(fixture.build(include, "-q", "stlInfo").getOutput())
        .contains("instruction >= 60%, branch >= 70%");

    // Turning Error Prone off would take NullAway with it, so the page locks both.
    for (String tool : List.of("errorProne", "nullAway")) {
      fixture.file("build.gradle.kts", applied + "sterling { " + tool + " { enabled = false } }\n");
      assertThat(fixture.buildAndFail(include, "stlInfo").getOutput())
          .contains(
              "The value for extension 'sterling' property '%s.enabled' cannot be changed any further."
                  .formatted(tool));
    }
  }

  // A build script for a build of precompiled script plugins that apply Sterling.
  private static String pluginBuildScript() {
    return """
    plugins { `kotlin-dsl` }

    repositories { gradlePluginPortal() }

    // This build runs in the Gradle daemon; the fixture's init script would otherwise give it
    // the consumer toolchain, which can be newer than the daemon's JDK.
    java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

    // Real builds depend on dev.balakmran.sterling:sterling-gradle-plugin.
    dependencies { implementation(files(%s)) }
    """
        .formatted(sterlingClasspath());
  }

  // TestKit's classpath for the plugin under test, as Kotlin string literals. TestKit injects it
  // into the root build only, so build-logic gets it as a file dependency.
  private static String sterlingClasspath() {
    Properties metadata = new Properties();
    try (InputStream in =
        MultiModuleTest.class
            .getClassLoader()
            .getResourceAsStream("plugin-under-test-metadata.properties")) {
      assertThat(in).describedAs("plugin-under-test-metadata.properties").isNotNull();
      metadata.load(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return Arrays.stream(metadata.getProperty("implementation-classpath").split(File.pathSeparator))
        .map(path -> "\"" + path.replace('\\', '/') + "\"")
        .collect(Collectors.joining(", "));
  }
}
