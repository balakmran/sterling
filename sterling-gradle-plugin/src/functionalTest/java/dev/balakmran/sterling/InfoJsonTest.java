package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** stlInfo --json: one line of JSON per project, for scripts and coding agents. */
class InfoJsonTest {
  private static final String JAVA_AND_STERLING =
      """
      import dev.balakmran.sterling.Profile

      plugins {
          java
          id("dev.balakmran.sterling")
      }

      repositories { mavenCentral() }
      """;

  @TempDir Path dir;

  // The JSON lines in a build's output, one per project.
  private static List<String> json(BuildResult result) {
    List<String> lines =
        result.getOutput().lines().filter(line -> line.startsWith("{\"schemaVersion\":")).toList();
    lines.forEach(line -> JsonSchemas.assertValid("stl-info.v1.schema.json", line));
    return lines;
  }

  @Test
  void aJavaProjectGetsOneLineWithTheToolchainAndReportPaths() {
    BuildResult result =
        new Fixture(dir)
            .file("build.gradle.kts", JAVA_AND_STERLING)
            .file("src/main/java/App.java", "public class App {}\n")
            .build("-q", "stlInfo", "--json");

    assertThat(outcome(result, ":stlInfo")).isEqualTo(TaskOutcome.SUCCESS);
    // The report paths are read without running the tasks that write them.
    for (String task : List.of(":compileJava", ":spotbugsMain", ":test", ":jacocoTestReport")) {
      assertThat(outcome(result, task)).describedAs(task).isNull();
    }
    assertThat(json(result))
        .singleElement()
        .asString()
        .contains("\"project\":\":\",\"profile\":\"STANDARD\",\"profileProperty\":null")
        .contains("\"javaToolchain\":{\"active\":true,\"version\":" + Fixture.javaVersion() + "}")
        .contains(
            "\"reports\":{\"sarif\":\"build/reports/spotbugs/main.sarif\","
                + "\"xml\":\"build/reports/spotbugs/main.xml\"}")
        .contains("\"reports\":{\"xml\":\"build/reports/jacoco/test/jacocoTestReport.xml\"}")
        .contains(
            "\"excludes\":[],\"testTasks\":[\"test\"],\"testedBy\":[],\"excludesMainClass\":false")
        .contains("\"projectDir\":\".\",\"findings\":\"build/sterling/findings.json\"");
    assertThat(result.getOutput()).doesNotContain("Profile:");
  }

  @Test
  void explicitSettingsAndTheProfilePropertyAreReported() {
    BuildResult result =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                JAVA_AND_STERLING
                    + """
                    sterling {
                        errorProne {
                            disable("UnusedVariable")
                            warn("SystemOut")
                            error("JavaUtilDate")
                        }
                        spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") }
                        coverage { instruction = 60 }
                    }
                    """)
            .build("-q", "stlInfo", "--json", "-Psterling.profile=lenient");

    assertThat(json(result))
        .singleElement()
        .asString()
        .contains("\"profile\":\"LENIENT\",\"profileProperty\":\"lenient\",\"attachToCheck\":false")
        .contains(
            "\"disabledChecks\":[\"UnusedVariable\"],\"warnChecks\":[\"SystemOut\"],"
                + "\"errorChecks\":[\"JavaUtilDate\"]")
        .contains("\"excludeFilter\":\"config/spotbugs-exclude.xml\"")
        .contains("\"instruction\":60,\"branch\":0");
  }

  @Test
  void theGroovyDslSetsCheckSeverities() {
    BuildResult result =
        new Fixture(dir)
            .file(
                "build.gradle",
                """
                plugins {
                    id 'java'
                    id 'dev.balakmran.sterling'
                }

                sterling {
                    errorProne {
                        disable 'UnusedVariable'
                        warn 'SystemOut'
                        error 'JavaUtilDate'
                    }
                }
                """)
            .build("-q", "stlInfo", "--json");

    assertThat(json(result))
        .singleElement()
        .asString()
        .contains(
            "\"disabledChecks\":[\"UnusedVariable\"],\"warnChecks\":[\"SystemOut\"],"
                + "\"errorChecks\":[\"JavaUtilDate\"]");
  }

  @Test
  void eachModulePrintsItsOwnLine() {
    String module = "plugins {\n    java\n    id(\"dev.balakmran.sterling\")\n}\n";
    BuildResult result =
        new Fixture(dir)
            .file("settings.gradle.kts", "rootProject.name = \"consumer\"\ninclude(\"a\", \"b\")\n")
            .file("a/build.gradle.kts", module)
            .file("b/build.gradle.kts", module)
            .build("-q", "stlInfo", "--json");

    assertThat(json(result))
        .hasSize(2)
        .anySatisfy(line ->
            assertThat(line).contains("\"project\":\":a\"").contains("\"projectDir\":\"a\""))
        .anySatisfy(line ->
            assertThat(line).contains("\"project\":\":b\"").contains("\"projectDir\":\"b\""));
  }

  @Test
  void withoutJavaTheToolchainIsInactiveAndThereAreNoReportsOrFindings() {
    BuildResult result =
        new Fixture(dir)
            .file("build.gradle.kts", "plugins { id(\"dev.balakmran.sterling\") }\n")
            .build("-q", "stlInfo", "--json");

    assertThat(json(result))
        .singleElement()
        .asString()
        .contains("\"javaToolchain\":{\"active\":false,\"reason\":\"java plugin not applied\"}")
        .doesNotContain("\"reports\"")
        .doesNotContain("\"projectDir\"")
        .doesNotContain("\"findings\"");
  }

  @Test
  void errorProneOffLeavesNullAwayEnabledButInactive() {
    BuildResult result =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                JAVA_AND_STERLING + "sterling { errorProne { enabled = false } }\n")
            .build("-q", "stlInfo", "--json");

    assertThat(json(result))
        .singleElement()
        .asString()
        .contains("\"nullAway\":{\"enabled\":true,\"active\":false");
  }

  @Test
  void anInvalidThresholdFailsAsInTextMode() {
    BuildResult result =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                "plugins { id(\"dev.balakmran.sterling\") }\n"
                    + "sterling { coverage { instruction = 120 } }\n")
            .buildAndFail("stlInfo", "--json");

    // Validation runs while the configuration is stored, before stlInfo would run.
    assertThat(outcome(result, ":stlInfo")).isNull();
    assertThat(result.getOutput())
        .contains("sterling.coverage.instruction must be between 0 and 100 (was 120).");
  }

  @Test
  void aSecondRunReusesTheConfigurationCache() {
    Fixture fixture = new Fixture(dir).file("build.gradle.kts", JAVA_AND_STERLING);
    fixture.build("stlInfo", "--json");

    BuildResult second = fixture.build("stlInfo", "--json");

    assertThat(second.getOutput()).contains("Configuration cache entry reused.");
    assertThat(json(second)).singleElement().asString().contains("\"schemaVersion\":1");
  }

  @Test
  void stlInfoCountsTheNullMarkedPackagesInTextAndJson() {
    Fixture fixture =
        new Fixture(dir)
            .file("build.gradle.kts", JAVA_AND_STERLING)
            .file("src/main/java/app/A.java", "package app;\nclass A {}\n")
            .file(
                "src/main/java/app/package-info.java",
                "@NullMarked\npackage app;\n\nimport org.jspecify.annotations.NullMarked;\n")
            .file("src/main/java/app/b/B.java", "package app.b;\nclass B {}\n")
            .file(
                "src/main/java/app/b/package-info.java",
                "@org.jspecify.annotations.NullMarked\npackage app.b;\n")
            .file("src/main/java/app/c/C.java", "package app.c;\nclass C {}\n")
            .file("src/main/java/app/d/D.java", "package app.d;\nclass D {}\n")
            .file("src/main/java/app/e/E.java", "package app.e;\nclass E {}\n")
            // Generated sources aren't the project's to mark.
            .file("build/generated/sources/gen/g/G.java", "package g;\nclass G {}\n")
            .file(
                "build.gradle.kts",
                JAVA_AND_STERLING
                    + "sourceSets.main { java.srcDir(\"build/generated/sources/gen\") }\n");

    BuildResult text = fixture.build("stlInfo");
    BuildResult json = fixture.build("-q", "stlInfo", "--json");

    assertThat(text.getOutput()).contains("; 2 of 5 main packages @NullMarked)");
    assertThat(json(json))
        .singleElement()
        .asString()
        .contains("\"schemaVersion\":1")
        .contains("\"consoleFormat\":1")
        .contains(
            "\"packages\":{\"total\":5,\"nullMarked\":2,\"nullUnmarked\":0,"
                + "\"unmarked\":[\"app.c\",\"app.d\",\"app.e\"]}");
  }

  private static final String SPLIT_PACKAGES_SCRIPT =
      JAVA_AND_STERLING + "sterling { nullAway { requireExplicitNullMarking = true } }\n";

  @Test
  void stlInfoReportsNullUnmarkedAndUnmarkedPackagesAndTheRequirementInTextAndJson() {
    Fixture fixture =
        new Fixture(dir)
            .file("build.gradle.kts", SPLIT_PACKAGES_SCRIPT)
            .file("src/main/java/app/A.java", "package app;\nclass A {}\n")
            .file("src/main/java/app/package-info.java", "@NullMarked\npackage app;\n")
            .file("src/main/java/app/legacy/L.java", "package app.legacy;\nclass L {}\n")
            .file(
                "src/main/java/app/legacy/package-info.java",
                "@org.jspecify.annotations.NullUnmarked\npackage app.legacy;\n")
            .file("src/main/java/app/zeta/Z.java", "package app.zeta;\nclass Z {}\n")
            .file("src/main/java/app/beta/B.java", "package app.beta;\nclass B {}\n");

    BuildResult text = fixture.build("stlInfo");
    BuildResult json = fixture.build("-q", "stlInfo", "--json");

    assertThat(text.getOutput())
        .contains(
            "; @NullMarked code only; explicit null marking required;"
                + " 1 of 4 main packages @NullMarked, 1 @NullUnmarked)");
    assertThat(json(json))
        .singleElement()
        .asString()
        .contains(
            "\"jspecifyMode\":false,\"requireExplicitNullMarking\":true,"
                + "\"packages\":{\"total\":4,\"nullMarked\":1,\"nullUnmarked\":1,"
                + "\"unmarked\":[\"app.beta\",\"app.zeta\"]}");
  }

  @Test
  void aNullMarkedModuleWithANullUnmarkedPackageLeavesNothingUnmarked() {
    Fixture fixture =
        new Fixture(dir)
            .file("build.gradle.kts", JAVA_AND_STERLING)
            .file("src/main/java/module-info.java", "@NullMarked\nmodule app {}\n")
            .file("src/main/java/app/A.java", "package app;\nclass A {}\n")
            .file("src/main/java/app/legacy/L.java", "package app.legacy;\nclass L {}\n")
            .file(
                "src/main/java/app/legacy/package-info.java",
                "@NullUnmarked\npackage app.legacy;\n")
            .file("src/main/java/app/b/B.java", "package app.b;\nclass B {}\n");

    BuildResult text = fixture.build("stlInfo");
    BuildResult json = fixture.build("-q", "stlInfo", "--json");

    assertThat(text.getOutput())
        .contains("; 2 of 3 main packages @NullMarked, 1 @NullUnmarked)")
        .doesNotContain("explicit null marking");
    assertThat(json(json))
        .singleElement()
        .asString()
        .contains(
            "\"requireExplicitNullMarking\":false,\"packages\":{\"total\":3,\"nullMarked\":2,"
                + "\"nullUnmarked\":1,\"unmarked\":[]}");
  }

  @Test
  void withoutTheJavaPluginThereIsNoCount() {
    BuildResult result =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                """
                plugins { id("dev.balakmran.sterling") }
                """)
            .build("-q", "stlInfo", "--json");

    assertThat(json(result)).singleElement().asString().doesNotContain("\"packages\"");
  }
}
