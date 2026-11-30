package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code nullAway.requireExplicitNullMarking}: Error Prone's {@code RequireExplicitNullMarking} on
 * {@code main}'s compilation only, while NullAway runs.
 */
class RequireExplicitNullMarkingTest {
  private static final String COMPILE = ":compileJava";
  private static final String CHECK = "[RequireExplicitNullMarking]";
  private static final String LOMBOK = "1.18.48";

  private static final String NULL_MARKED =
      """
      @NullMarked
      package app;

      import org.jspecify.annotations.NullMarked;
      """;

  private static final String NULL_UNMARKED =
      """
      @NullUnmarked
      package legacy;

      import org.jspecify.annotations.NullUnmarked;
      """;

  private static final String TURN_ON =
      "sterling { nullAway { requireExplicitNullMarking = true } }\n";

  @TempDir Path dir;

  private Fixture fixture(String script) {
    return new Fixture(dir)
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }

            repositories { mavenCentral() }

            """
                + script)
        .file("src/main/java/app/App.java", "package app;\n\npublic class App {}\n");
  }

  @Test
  void anUnmarkedMainClassFailsCompilationWhenRequired() {
    BuildResult result = fixture(TURN_ON).buildAndFail("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains(CHECK);
  }

  @Test
  void anUnmarkedMainClassCompilesByDefaultUnderEveryProfile() {
    Fixture fixture = fixture("");

    for (String profile : new String[] {"lenient", "standard", "strict"}) {
      BuildResult result = fixture.build("compileJava", "--rerun", "-Psterling.profile=" + profile);

      assertThat(outcome(result, COMPILE)).describedAs(profile).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(result.getOutput()).describedAs(profile).doesNotContain(CHECK);
    }
  }

  @Test
  void settingItBackToFalseTurnsTheCheckOff() {
    BuildResult result =
        fixture("sterling { nullAway { requireExplicitNullMarking = false } }")
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
  }

  // package-info files in main only: the other source sets have none.
  private Fixture markedPackagesAndUnmarkedOtherSourceSets() {
    return fixture(
            """
            apply(plugin = "java-test-fixtures")

            testing {
                suites {
                    register<JvmTestSuite>("integrationTest")
                }
            }

            """
                + TURN_ON)
        .file("src/main/java/app/package-info.java", NULL_MARKED)
        .file("src/main/java/legacy/package-info.java", NULL_UNMARKED)
        .file("src/main/java/legacy/Old.java", "package legacy;\n\npublic class Old {}\n")
        .file("src/test/java/app/AppCheck.java", "package app;\n\nclass AppCheck {}\n")
        .file("src/integrationTest/java/app/It.java", "package app;\n\nclass It {}\n")
        .file("src/testFixtures/java/app/Fx.java", "package app;\n\npublic class Fx {}\n");
  }

  @Test
  void nullMarkedAndNullUnmarkedPackagesPassAndOtherSourceSetsAreNotChecked() {
    BuildResult result =
        markedPackagesAndUnmarkedOtherSourceSets()
            .build(
                "compileJava",
                "compileTestJava",
                "compileIntegrationTestJava",
                "compileTestFixturesJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":compileTestJava")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":compileIntegrationTestJava")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":compileTestFixturesJava")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain(CHECK);
  }

  @Test
  void aNullMarkedModuleWithANullUnmarkedPackagePasses() {
    BuildResult result =
        fixture(TURN_ON)
            .file(
                "src/main/java/module-info.java",
                """
                import org.jspecify.annotations.NullMarked;

                @NullMarked
                module app {
                  requires static org.jspecify;

                  exports app;
                  exports legacy;
                }
                """)
            .file("src/main/java/legacy/package-info.java", NULL_UNMARKED)
            .file("src/main/java/legacy/Old.java", "package legacy;\n\npublic class Old {}\n")
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain(CHECK);
  }

  @Test
  void aClassInTheDefaultPackageMustBeAnnotatedItself() {
    Fixture fixture =
        fixture(TURN_ON)
            .file("src/main/java/app/package-info.java", NULL_MARKED)
            .file("src/main/java/Root.java", "public class Root {}\n");

    BuildResult failed = fixture.buildAndFail("compileJava");

    assertThat(outcome(failed, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(failed.getOutput()).contains(CHECK).contains("Root.java");

    fixture.file(
        "src/main/java/Root.java",
        """
        import org.jspecify.annotations.NullMarked;

        @NullMarked
        public class Root {}
        """);

    assertThat(outcome(fixture.build("compileJava"), COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void errorsAsWarningsMakesItAWarningUnderLenient() {
    BuildResult result = fixture(TURN_ON).build("compileJava", "-Psterling.profile=lenient");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).contains("warning: " + CHECK);
  }

  @Test
  void itDoesNothingAndNullAwayIsntResolvedWhileNullAwayIsOff() {
    Fixture fixture = fixture("sterling { nullAway { enabled = false } }\n" + TURN_ON);

    assertThat(outcome(fixture.build("compileJava"), COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.build("dependencies", "--configuration", "annotationProcessor").getOutput())
        .doesNotContain("nullaway");
  }

  @Test
  void itDoesNothingWhileErrorProneIsOff() {
    Fixture fixture = fixture("sterling { errorProne { enabled = false } }\n" + TURN_ON);

    assertThat(outcome(fixture.build("compileJava"), COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.build("dependencies", "--configuration", "annotationProcessor").getOutput())
        .doesNotContain("nullaway")
        .doesNotContain("error_prone_core");
  }

  @Test
  void disablingTheCheckByNameTurnsItOffWhileNullAwayRuns() {
    BuildResult result =
        fixture(TURN_ON + "sterling { errorProne { disable(\"RequireExplicitNullMarking\") } }\n")
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain(CHECK);
  }

  @Test
  void disablingTheCheckByNameStillCompilesWhileNullAwayIsOff() {
    Fixture fixture =
        fixture(
            TURN_ON
                + """
                sterling {
                    errorProne { disable("RequireExplicitNullMarking") }
                    nullAway { enabled = false }
                }
                """);

    assertThat(outcome(fixture.build("compileJava"), COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.build("dependencies", "--configuration", "annotationProcessor").getOutput())
        .doesNotContain("nullaway");
  }

  @Test
  void lombokAndGeneratedSourcesNeedNoNullMarking() {
    BuildResult result =
        fixture(
                """
                dependencies {
                    compileOnly("org.projectlombok:lombok:%s")
                    annotationProcessor("org.projectlombok:lombok:%s")
                }

                sourceSets {
                    main {
                        java.srcDir("build/generated/openapi/java/main")
                        java.srcDir("build/generated/mapstruct/java/main")
                    }
                }

                """
                        .formatted(LOMBOK, LOMBOK)
                    + TURN_ON)
            .file("src/main/java/app/package-info.java", NULL_MARKED)
            .file(
                "src/main/java/app/Order.java",
                """
                package app;

                import lombok.Builder;
                import lombok.Data;

                @Data
                @Builder
                public class Order {
                  private String id;
                }
                """)
            // OpenAPI- and MapStruct-style output in unmarked packages, under build/generated.
            .file(
                "build/generated/openapi/java/main/gen/api/OrderDto.java",
                "package gen.api;\n\npublic class OrderDto {}\n")
            .file(
                "build/generated/mapstruct/java/main/gen/map/OrderMapperImpl.java",
                "package gen.map;\n\npublic class OrderMapperImpl {}\n")
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain(CHECK);
  }
}
