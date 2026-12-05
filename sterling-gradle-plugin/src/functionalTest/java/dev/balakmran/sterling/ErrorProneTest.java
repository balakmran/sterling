package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Error Prone inside compilation, run by stlLint behind the errorProne flag. */
class ErrorProneTest {
  private static final String COMPILE = ":compileJava";

  // An exception created but never thrown: DeadException, an error-level check.
  private static final String DEAD_EXCEPTION =
      """
      package app;

      public class App {
        public void run() {
          new IllegalStateException("never thrown");
        }
      }
      """;

  // toString() without @Override: MissingOverride, a warning-level check.
  private static final String MISSING_OVERRIDE =
      """
      package app;

      public class App {
        public String toString() {
          return "app";
        }
      }
      """;

  // A NullAway finding beside DEAD_EXCEPTION's, in a @NullMarked package.
  private static final String NULL_MARKED =
      """
      @NullMarked
      package app;

      import org.jspecify.annotations.NullMarked;
      """;

  private static final String DEAD_AND_NULL =
      """
      package app;

      import org.jspecify.annotations.Nullable;

      public class App {
        static @Nullable String find() {
          return null;
        }

        public int length() {
          new IllegalStateException("never thrown");
          return find().length();
        }
      }
      """;

  private static final String LENIENT =
      "sterling { profile = dev.balakmran.sterling.Profile.LENIENT }\n";

  // java.util.Date: JavaUtilDate, a warning-level check.
  private static final String USES_DATE =
      """
      package app;

      import java.util.Date;

      public class App {
        public long now() {
          return new Date().getTime();
        }
      }
      """;

  // Printing to standard output: SystemOut, a check that is off by default.
  private static final String PRINTS =
      """
      package app;

      public class App {
        public void run() {
          System.out.println("app");
        }
      }
      """;

  // An integrationTest suite and test fixtures beside main and test.
  private static final String EXTRA_SOURCE_SETS =
      """
      apply(plugin = "java-test-fixtures")

      testing {
          suites {
              register<JvmTestSuite>("integrationTest")
          }
      }

      """;

  private static final String CLEAN =
      """
      package app;

      public class App {}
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

            """
                + sterling);
  }

  @Test
  void anErrorLevelFindingFailsCompilation() {
    BuildResult result =
        fixture("").file("src/main/java/app/App.java", DEAD_EXCEPTION).buildAndFail("stlLint");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("[DeadException]");
  }

  @Test
  void stlLintCompilesEverySourceSet() {
    Fixture fixture =
        fixture(EXTRA_SOURCE_SETS)
            .file("src/main/java/app/App.java", CLEAN)
            .file("src/test/java/app/Unit.java", CLEAN.replace("App", "Unit"))
            .file("src/integrationTest/java/app/It.java", CLEAN.replace("App", "It"))
            .file("src/testFixtures/java/app/Fx.java", CLEAN.replace("App", "Fx"));

    BuildResult result = fixture.build("stlLint");

    for (String compile :
        new String[] {
          ":compileJava",
          ":compileTestJava",
          ":compileIntegrationTestJava",
          ":compileTestFixturesJava"
        }) {
      assertThat(outcome(result, compile)).as(compile).isEqualTo(TaskOutcome.SUCCESS);
    }
  }

  @Test
  void anErrorLevelFindingInAnIntegrationTestSuiteOrTestFixturesFailsStlLint() {
    Fixture fixture =
        fixture(EXTRA_SOURCE_SETS)
            .file("src/main/java/app/App.java", CLEAN)
            .file("src/integrationTest/java/app/It.java", DEAD_EXCEPTION.replace("App", "It"))
            .file("src/testFixtures/java/app/Fx.java", DEAD_EXCEPTION.replace("App", "Fx"));

    BuildResult result = fixture.buildAndFail("stlLint", "--continue");

    assertThat(outcome(result, ":compileIntegrationTestJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, ":compileTestFixturesJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("It.java").contains("Fx.java");
  }

  @Test
  void stlLintCompilesNothingWhileErrorProneIsOff() {
    Fixture fixture =
        fixture(EXTRA_SOURCE_SETS + "sterling { errorProne { enabled = false } }")
            .file("src/main/java/app/App.java", CLEAN)
            .file("src/integrationTest/java/app/It.java", CLEAN.replace("App", "It"));

    BuildResult result = fixture.build("stlLint");

    assertThat(outcome(result, ":compileJava")).isNull();
    assertThat(outcome(result, ":compileIntegrationTestJava")).isNull();
  }

  @Test
  void errorProneDisabledSkipsSourceSetsAddedAfterSterling() {
    Fixture fixture =
        fixture(
                EXTRA_SOURCE_SETS
                    + "sourceSets { create(\"extra\") }\n"
                    + "sterling { errorProne { enabled = false } }")
            .file("src/main/java/app/App.java", DEAD_EXCEPTION)
            .file("src/integrationTest/java/app/It.java", DEAD_EXCEPTION.replace("App", "It"))
            .file("src/testFixtures/java/app/Fx.java", DEAD_EXCEPTION.replace("App", "Fx"))
            .file("src/extra/java/app/Ex.java", DEAD_EXCEPTION.replace("App", "Ex"));

    BuildResult result =
        fixture.build(
            "compileJava",
            "compileIntegrationTestJava",
            "compileTestFixturesJava",
            "compileExtraJava");

    for (String compile :
        new String[] {
          ":compileJava",
          ":compileIntegrationTestJava",
          ":compileTestFixturesJava",
          ":compileExtraJava"
        }) {
      assertThat(outcome(result, compile)).as(compile).isEqualTo(TaskOutcome.SUCCESS);
    }
  }

  @Test
  void errorProneDisabledDownloadsNeitherItNorNullAwayNorJspecify() {
    Fixture fixture =
        fixture("sterling { errorProne { enabled = false } }")
            .file("src/main/java/app/App.java", DEAD_EXCEPTION);

    assertThat(outcome(fixture.build("compileJava"), COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.build("dependencies", "--configuration", "annotationProcessor").getOutput())
        .doesNotContain("error_prone_core")
        .doesNotContain("nullaway");
    assertThat(fixture.build("dependencies", "--configuration", "compileClasspath").getOutput())
        .doesNotContain("jspecify");
  }

  @Test
  void errorProneEnabledDeclaresThePinnedCore() {
    BuildResult result =
        fixture("").build("dependencies", "--configuration", "annotationProcessor");

    assertThat(result.getOutput())
        .contains(
            "com.google.errorprone:error_prone_core:"
                + System.getProperty("sterling.errorproneVersion"));
  }

  @Test
  void warningsFailCompilationOnlyWhileWarningsAsErrorsIsOn() {
    Fixture fixture =
        fixture("sterling { errorProne { warningsAsErrors = true } }")
            .file("src/main/java/app/App.java", MISSING_OVERRIDE);
    BuildResult strict = fixture.buildAndFail("compileJava");
    assertThat(outcome(strict, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(strict.getOutput()).contains("[MissingOverride]");

    fixture.file("build.gradle.kts", fixture.read("build.gradle.kts").replace("= true", "= false"));
    assertThat(outcome(fixture.build("compileJava"), COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void aDisabledCheckNoLongerFailsCompilation() {
    BuildResult result =
        fixture("sterling { errorProne { disable(\"DeadException\") } }")
            .file("src/main/java/app/App.java", DEAD_EXCEPTION)
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void errorMakesACheckFailCompilationExceptOnLenient() {
    Fixture fixture =
        fixture("sterling { errorProne { error(\"JavaUtilDate\") } }\n")
            .file("src/main/java/app/App.java", USES_DATE);

    BuildResult standard = fixture.buildAndFail("compileJava");

    assertThat(outcome(standard, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(standard.getOutput()).contains("error: [JavaUtilDate]");

    fixture.file("build.gradle.kts", fixture.read("build.gradle.kts") + LENIENT);
    BuildResult lenient = fixture.build("compileJava");

    assertThat(outcome(lenient, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(lenient.getOutput()).contains("warning: [JavaUtilDate]");
  }

  @Test
  void warnTurnsACheckOnAsAWarningThatFailsOnlyOnStrict() {
    Fixture fixture =
        fixture("sterling { errorProne { warn(\"SystemOut\") } }\n")
            .file("src/main/java/app/App.java", PRINTS);

    BuildResult standard = fixture.build("compileJava");

    assertThat(outcome(standard, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(standard.getOutput()).contains("warning: [SystemOut]");

    fixture.file(
        "build.gradle.kts",
        fixture.read("build.gradle.kts")
            + "sterling { profile = dev.balakmran.sterling.Profile.STRICT }\n");
    BuildResult strict = fixture.buildAndFail("compileJava");

    assertThat(outcome(strict, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(strict.getOutput()).contains("[SystemOut]");
  }

  @Test
  void nullAwayChecksAreLeftOutWhileNullAwayIsOff() {
    BuildResult result =
        fixture(
                """
                sterling {
                    nullAway { enabled = false }
                    errorProne {
                        error("NullAway")
                        warn("RequireExplicitNullMarking")
                    }
                }
                """)
            .file("src/main/java/app/App.java", CLEAN)
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void aModuleCanEnforceACheckItsConventionTurnedOff() {
    BuildResult result =
        new Fixture(dir)
            .file("settings.gradle.kts", "rootProject.name = \"consumer\"\ninclude(\"app\")\n")
            .file(
                "build.gradle.kts",
                """
                plugins { id("dev.balakmran.sterling") apply false }

                subprojects {
                    apply(plugin = "java")
                    apply(plugin = "dev.balakmran.sterling")
                    repositories { mavenCentral() }
                    configure<dev.balakmran.sterling.SterlingExtension> {
                        errorProne { disable("JavaUtilDate") }
                    }
                }
                """)
            .file("app/build.gradle.kts", "sterling { errorProne { error(\"JavaUtilDate\") } }\n")
            .file("app/src/main/java/app/App.java", USES_DATE)
            .buildAndFail("stlLint");

    assertThat(outcome(result, ":app:compileJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("error: [JavaUtilDate]");
  }

  @Test
  void aSeverityOnOptionsErrorproneWinsOverSterlings() {
    Fixture fixture =
        fixture(
                """
                sterling { errorProne { error("JavaUtilDate") } }

                tasks.withType<JavaCompile>().configureEach {
                    options.errorprone.warn("JavaUtilDate")
                }
                """)
            .file("src/main/java/app/App.java", USES_DATE);
    // The Kotlin extension's import, for options.errorprone.
    fixture.file(
        "build.gradle.kts",
        "import net.ltgt.gradle.errorprone.errorprone\n\n" + fixture.read("build.gradle.kts"));

    BuildResult result = fixture.build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).contains("warning: [JavaUtilDate]");
  }

  @Test
  void generatedSourcesUnderBuildGeneratedAreSkipped() {
    BuildResult result =
        fixture("sourceSets.main { java.srcDir(\"build/generated/sources/openapi\") }\n")
            .file("build/generated/sources/openapi/app/App.java", DEAD_EXCEPTION)
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void stlLintCompilesMainAndTestSources() {
    BuildResult result =
        fixture("")
            .file("src/main/java/app/App.java", "package app;\n\npublic class App {}\n")
            .build("stlLint");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":compileTestJava")).isNotNull();
  }

  @Test
  void lenientReportsErrorLevelFindingsAsWarningsAndStandardFailsOnThem() {
    Fixture fixture =
        fixture(LENIENT)
            .file("src/main/java/app/package-info.java", NULL_MARKED)
            .file("src/main/java/app/App.java", DEAD_AND_NULL);

    BuildResult lenient = fixture.build("compileJava");
    assertThat(outcome(lenient, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(lenient.getOutput())
        .contains("warning: [DeadException]")
        .contains("warning: [NullAway]");

    fixture.file(
        "build.gradle.kts", fixture.read("build.gradle.kts").replace("LENIENT", "STANDARD"));
    BuildResult standard = fixture.buildAndFail("compileJava");
    assertThat(outcome(standard, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(standard.getOutput()).contains("error: [DeadException]");
  }

  @Test
  void errorsAsWarningsSetOnStandardDemotesErrorsToo() {
    BuildResult result =
        fixture("sterling { errorProne { errorsAsWarnings = true } }\n")
            .file("src/main/java/app/App.java", DEAD_EXCEPTION)
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).contains("warning: [DeadException]");
  }

  @Test
  void errorsAsWarningsTogetherWithWarningsAsErrorsFailsNamingBothSettings() {
    BuildResult result =
        fixture(LENIENT + "sterling { errorProne { warningsAsErrors = true } }\n")
            .file("src/main/java/app/App.java", DEAD_EXCEPTION)
            .buildAndFail("compileJava");

    assertThat(result.getOutput())
        .contains("sterling.errorProne.errorsAsWarnings")
        .contains("sterling.errorProne.warningsAsErrors");
  }

  @Test
  void lenientPrintsMoreThanJavacsDefaultCapOf100Warnings() {
    Fixture fixture = fixture(LENIENT);
    for (int i = 0; i < 150; i++) {
      fixture.file(
          "src/main/java/app/C" + i + ".java",
          "package app;\n\npublic class C"
              + i
              + " {\n  public String toString() {\n    return \"c\";\n  }\n}\n");
    }

    BuildResult result = fixture.build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput().split("warning: \\[MissingOverride\\]", -1)).hasSize(151);
  }

  @Test
  void errorsAsWarningsDoesNothingWhileErrorProneIsOff() {
    BuildResult result =
        fixture(LENIENT + "sterling { errorProne { enabled = false } }\n")
            .file("src/main/java/app/App.java", DEAD_EXCEPTION)
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain("DeadException");
  }

  @Test
  void lenientAcceptsWarningsAsErrorsWhileErrorProneIsOff() {
    BuildResult result =
        fixture(LENIENT + "sterling { errorProne { enabled = false; warningsAsErrors = true } }\n")
            .file("src/main/java/app/App.java", DEAD_EXCEPTION)
            .build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
  }
}
