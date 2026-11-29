package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The warning and the stlInfo line for modules Sterling doesn't fully support. */
class UnsupportedModulesTest {
  private static final String KOTLIN_WARNING = "Sterling checks only the Java sources of :";
  private static final String ANDROID_WARNING = "Sterling does nothing in :";

  @TempDir Path dir;

  @Test
  void aKotlinModuleIsWarnedAboutOnceAndStlInfoListsTheKotlinPlugin() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                """
                plugins {
                    kotlin("jvm") version "2.4.21"
                    id("dev.balakmran.sterling")
                }

                repositories { mavenCentral() }
                """)
            .file("src/main/java/App.java", "public class App {}\n");

    BuildResult text = fixture.build("stlInfo");
    BuildResult json = fixture.build("-q", "stlInfo", "--json");

    assertThat(outcome(text, ":stlInfo")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(text.getOutput().split(KOTLIN_WARNING, -1)).hasSize(2);
    assertThat(text.getOutput()).contains("Not supported:        org.jetbrains.kotlin.jvm");
    assertThat(json.getOutput()).contains("\"unsupportedPlugins\":[\"org.jetbrains.kotlin.jvm\"]");
  }

  @Test
  void anAndroidModuleIsWarnedAboutAndGetsOnlyTheStlTasks() {
    // A stand-in for the Android plugin: an included build's plugin with the same ID.
    Fixture fixture =
        new Fixture(dir)
            .file(
                "settings.gradle.kts",
                """
                pluginManagement { includeBuild("build-logic") }
                rootProject.name = "consumer"
                """)
            .file("build-logic/settings.gradle.kts", "rootProject.name = \"build-logic\"\n")
            .file(
                "build-logic/build.gradle.kts",
                """
                plugins { `kotlin-dsl` }

                repositories { gradlePluginPortal() }

                // build-logic runs in the Gradle daemon; the fixture's init script would otherwise
                // give it the consumer toolchain, which can be newer than the daemon's JDK.
                java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
                """)
            .file("build-logic/src/main/kotlin/com.android.library.gradle.kts", "// a stand-in\n")
            .file(
                "build.gradle.kts",
                """
                plugins {
                    id("com.android.library")
                    id("dev.balakmran.sterling")
                }
                """);

    BuildResult info = fixture.build("stlInfo");
    BuildResult tasks = fixture.build("tasks", "--all");

    assertThat(info.getOutput()).contains(ANDROID_WARNING);
    assertThat(info.getOutput()).contains("Not supported:        com.android.library");
    assertThat(tasks.getOutput())
        .contains("stlInfo")
        .contains("stlCheck")
        .doesNotContain("spotlessJava")
        .doesNotContain("spotbugsMain")
        .doesNotContain("jacocoTestReport");
  }

  @Test
  void aJavaModuleGetsNeitherWarningNorLine() {
    BuildResult result =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                """
                plugins {
                    java
                    id("dev.balakmran.sterling")
                }
                """)
            .build("stlInfo");

    assertThat(result.getOutput())
        .doesNotContain(KOTLIN_WARNING)
        .doesNotContain(ANDROID_WARNING)
        .doesNotContain("Not supported");
  }
}
