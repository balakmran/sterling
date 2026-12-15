package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SpotBugs on the main classes, run by stlBugs behind the spotbugs flag. */
class SpotbugsTest {
  private static final String SPOTBUGS = ":spotbugsMain";
  private static final String SUMMARY = ":stlBugsSummary";

  // Dereferences a value that is always null: a high-priority correctness bug.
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

  private static final String EXCLUDES_BAD =
      """
      <FindBugsFilter>
        <Match>
          <Class name="app.Bad"/>
        </Match>
      </FindBugsFilter>
      """;

  // Returns a mutable field: EI_EXPOSE_REP, which Sterling's default filter excludes.
  private static final String HOLDER =
      """
      package app;

      import java.util.Date;

      public class Holder {
        private final Date created = new Date();

        public Date created() {
          return created;
        }
      }
      """;

  // Declares throws Exception: a finding SpotBugs reports only at low confidence.
  private static final String THROWS_EXCEPTION =
      """
      package app;

      public class Job {
        public void run() throws Exception {
          if (System.nanoTime() < 0) {
            throw new Exception("never");
          }
        }
      }
      """;

  // Prints the effort and report level spotbugsMain will run with.
  private static final String PRINT_LEVELS =
      """

      abstract class PrintLevels : DefaultTask() {
          @get:Input abstract val levels: Property<String>

          @TaskAction fun print() = println("SPOTBUGS " + levels.get())
      }

      tasks.register<PrintLevels>("printLevels") {
          levels = tasks.named<com.github.spotbugs.snom.SpotBugsTask>("spotbugsMain")
              .flatMap { task -> task.effort.zip(task.reportLevel) { e: Any, r: Any -> "$e $r" } }
      }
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
  void aBugFailsStlBugsAndWritesHtmlXmlAndSarifReports() {
    BuildResult result =
        fixture("").file("src/main/java/app/Bad.java", BAD).buildAndFail("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(dir.resolve("build/reports/spotbugs"))
        .isDirectoryContaining("glob:**.html")
        .isDirectoryContaining("glob:**.xml")
        .isDirectoryContaining("glob:**.sarif");
  }

  @Test
  void spotbugsJvmRunsHeadlessWithFewCompilerThreads() {
    BuildResult result =
        fixture("").file("src/main/java/app/Holder.java", HOLDER).build("stlBugs", "--info");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput())
        .containsPattern(
            "Command: .*-Djava\\.awt\\.headless=true -XX:CICompilerCount=3 .*FindBugs2");
  }

  @Test
  void aBugIsPrintedWithItsPathLineAndPattern() {
    BuildResult result =
        fixture("").file("src/main/java/app/Bad.java", BAD).buildAndFail("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, SUMMARY)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput())
        .containsPattern("(?m)^src/main/java/app/Bad\\.java:6 \\[SpotBugs:NP_[A-Z_]+\\] .*text");
  }

  private static final String BASELINE = "config/spotbugs/baseline.xml";

  private static final String BASELINE_SETTING =
      "sterling { spotbugs { baselineFile = file(\"" + BASELINE + "\") } }\n";

  // A project whose one finding, in Bad, is taken as the baseline; Bad's finding is then known.
  private Fixture baselined() {
    Fixture fixture = fixture("").file("src/main/java/app/Bad.java", BAD);
    fixture.buildAndFail("stlBugs");
    fixture
        .file(BASELINE, fixture.read("build/reports/spotbugs/main.xml"))
        .file("build.gradle.kts", fixture.read("build.gradle.kts") + BASELINE_SETTING);
    return fixture;
  }

  @Test
  void aBaselinedFindingPassesAndOnlyANewOneFailsAndIsPrinted() {
    Fixture fixture = baselined();

    BuildResult known = fixture.build("stlBugs");
    assertThat(outcome(known, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(known.getOutput()).doesNotContain("[SpotBugs:");

    fixture.file("src/main/java/app/Worse.java", BAD.replace("Bad", "Worse"));
    BuildResult added = fixture.buildAndFail("stlBugs");

    assertThat(outcome(added, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(added.getOutput())
        .contains("src/main/java/app/Worse.java:6 [SpotBugs:")
        .doesNotContain("app/Bad.java");
  }

  @Test
  void aBaselinedFindingStaysSuppressedWhenItsLineMoves() {
    Fixture fixture = baselined();
    // Adds lines above the finding without adding a finding of its own.
    fixture.file(
        "src/main/java/app/Bad.java",
        BAD.replace(
            "public int length() {",
            "public int zero() {\n    return 0;\n  }\n\n  public int length() {"));

    BuildResult result = fixture.build("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("build/reports/spotbugs/main.xml")).doesNotContain("<BugInstance");
  }

  @Test
  void renamingTheMethodOfABaselinedFindingBringsItBack() {
    Fixture fixture = baselined();
    fixture.file(
        "src/main/java/app/Bad.java", BAD.replace("public int length()", "public int size()"));

    BuildResult result = fixture.buildAndFail("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("src/main/java/app/Bad.java:6 [SpotBugs:");
  }

  @Test
  void aBaselineFileThatDoesntExistFailsSpotbugsMain() {
    BuildResult result =
        fixture(BASELINE_SETTING)
            .file("src/main/java/app/Holder.java", HOLDER)
            .buildAndFail("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
  }

  @Test
  void printsFiftyFindingsThenPointsAtTheReport() {
    Fixture fixture = fixture("");
    for (int i = 0; i < 51; i++) {
      fixture.file("src/main/java/app/Bad" + i + ".java", BAD.replace("Bad", "Bad" + i));
    }

    BuildResult result = fixture.buildAndFail("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput().lines().filter(line -> line.contains(" [SpotBugs:"))).hasSize(50);
    assertThat(result.getOutput()).contains("... and 1 more: build/reports/spotbugs/main.html");
  }

  @Test
  void noFindingsPrintNothing() {
    BuildResult result = fixture("").file("src/main/java/app/Holder.java", HOLDER).build("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, SUMMARY)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain("[SpotBugs:");
  }

  @Test
  void spotbugsDisabledStlBugsDoesntRunIt() {
    BuildResult result =
        fixture("sterling { spotbugs { enabled = false } }")
            .file("src/main/java/app/Bad.java", BAD)
            .build("stlBugs");

    assertThat(outcome(result, ":stlBugs")).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(outcome(result, SPOTBUGS)).isNull();
    assertThat(outcome(result, SUMMARY)).isNull();
  }

  @Test
  void theProjectsFilterAndSterlingsDefaultFilterBothApply() {
    BuildResult result =
        fixture("sterling { spotbugs { excludeFilter = file(\"config/spotbugs-exclude.xml\") } }")
            .file("config/spotbugs-exclude.xml", EXCLUDES_BAD)
            .file("src/main/java/app/Bad.java", BAD)
            .file("src/main/java/app/Holder.java", HOLDER)
            .build("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":stlSpotbugsFilter")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void aFilterInSpotBugsOwnBlockIsIgnoredWithAWarning() {
    Fixture fixture =
        fixture("spotbugs { excludeFilter = file(\"config/spotbugs-exclude.xml\") }")
            .file("settings.gradle.kts", "rootProject.name = \"demo\"\n")
            .file("config/spotbugs-exclude.xml", EXCLUDES_BAD)
            .file("src/main/java/app/Bad.java", BAD);

    BuildResult result = fixture.buildAndFail("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput())
        .containsOnlyOnce(
            "Warning: stlBugs ignores spotbugs { excludeFilter } in root project 'demo',");
    assertThat(fixture.build("help").getOutput()).doesNotContain("Warning:");
  }

  @Test
  void aFilterInBothBlocksIsNotWarnedAbout() {
    BuildResult result =
        fixture(
                """
                spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") }
                sterling { spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") } }
                """)
            .file("config/spotbugs-exclude.xml", EXCLUDES_BAD)
            .file("src/main/java/app/Bad.java", BAD)
            .build("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain("Warning:");
  }

  @Test
  void anIgnoredFilterIsNoConcernWithSpotbugsOff() {
    BuildResult result =
        fixture(
                """
                spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") }
                sterling { spotbugs { enabled = false } }
                """)
            .file("src/main/java/app/Bad.java", BAD)
            .build("stlBugs");

    assertThat(outcome(result, ":stlBugs")).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(outcome(result, SPOTBUGS)).isNull();
    assertThat(result.getOutput()).doesNotContain("Warning:");
  }

  @Test
  void aFilterOnTheTaskItselfIsUsedWithoutAWarning() {
    BuildResult result =
        fixture(
                """
                spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") }
                tasks.named<com.github.spotbugs.snom.SpotBugsTask>("spotbugsMain") {
                    excludeFilter = file("config/spotbugs-exclude.xml")
                }
                """)
            .file("config/spotbugs-exclude.xml", EXCLUDES_BAD)
            .file("src/main/java/app/Bad.java", BAD)
            .build("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).doesNotContain("Warning:");
  }

  @Test
  void anIgnoredFilterThatATaskWritesDoesntFailTheBuild() {
    // Gradle refuses to read a value mapped from a task's output before that task ran.
    BuildResult result =
        fixture(
                """
                abstract class WriteFilter : DefaultTask() {
                    @get:OutputFile abstract val out: RegularFileProperty

                    @TaskAction fun write() = out.get().asFile.writeText("<FindBugsFilter/>")
                }

                val writeFilter = tasks.register<WriteFilter>("writeFilter") {
                    out = layout.buildDirectory.file("filter.xml")
                }

                spotbugs {
                    excludeFilter = layout.file(writeFilter.flatMap { it.out }.map { it.asFile })
                }
                """)
            .file("src/main/java/app/Holder.java", HOLDER)
            .build("stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).containsOnlyOnce("Warning: stlBugs ignores");
  }

  @Test
  void aBaselineThatIgnoresTheFilterIsWarnedAbout() {
    BuildResult result =
        fixture(
                """
                spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") }
                sterling { spotbugs { baselineFile = file("config/baseline.xml") } }
                """)
            .file("config/spotbugs-exclude.xml", EXCLUDES_BAD)
            .file("src/main/java/app/Bad.java", BAD)
            .build("stlBugsBaseline");

    assertThat(outcome(result, ":stlBugsBaseline")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput()).containsOnlyOnce("Warning: stlBugsBaseline ignores");
  }

  @Test
  void aFilterSetOnSpotbugsMainOnlyIsStillWarnedAboutForTheBaseline() {
    BuildResult result =
        fixture(
                """
                spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") }
                sterling { spotbugs { baselineFile = file("config/baseline.xml") } }
                tasks.named<com.github.spotbugs.snom.SpotBugsTask>("spotbugsMain") {
                    excludeFilter = file("config/spotbugs-exclude.xml")
                }
                """)
            .file("config/spotbugs-exclude.xml", EXCLUDES_BAD)
            .file("src/main/java/app/Bad.java", BAD)
            .build("stlBugsBaseline", "stlBugs");

    assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(result.getOutput())
        .containsOnlyOnce("Warning: stlBugsBaseline ignores")
        .doesNotContain("Warning: stlBugs ignores");
  }

  @Test
  void spotbugsDoesntAttachToCheckItself() {
    // With the gate detached, a SpotBugs run under check would be its own doing.
    BuildResult result =
        fixture("sterling { attachToCheck = false }")
            .file("src/main/java/app/Bad.java", BAD)
            .build("check");

    assertThat(outcome(result, SPOTBUGS)).isNull();
  }

  @Test
  void aLowConfidenceFindingPassesUntilTheReportLevelIsLow() {
    Fixture standard = fixture("").file("src/main/java/app/Job.java", THROWS_EXCEPTION);
    assertThat(outcome(standard.build("stlBugs"), SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);

    BuildResult low =
        fixture(
                """
                sterling {
                    spotbugs { reportLevel = dev.balakmran.sterling.SpotbugsSettings.Confidence.LOW }
                }
                """)
            .buildAndFail("stlBugs");
    assertThat(outcome(low, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
  }

  @Test
  void theProfileSetsTheEffortAndReportLevel() {
    Fixture fixture = fixture(PRINT_LEVELS);

    assertThat(fixture.build("printLevels").getOutput()).contains("SPOTBUGS DEFAULT MEDIUM");
    assertThat(fixture.build("printLevels", "-Psterling.profile=strict").getOutput())
        .contains("SPOTBUGS MAX MEDIUM");
    assertThat(fixture.build("printLevels", "-Psterling.profile=lenient").getOutput())
        .contains("SPOTBUGS DEFAULT HIGH");
  }

  @Test
  void sterlingSettingsWinOverTheProfileAndTheProjectsSpotbugsBlockWinsOverBoth() {
    String sterling =
        """
        sterling {
            spotbugs {
                effort = dev.balakmran.sterling.SpotbugsSettings.Effort.MIN
                reportLevel = dev.balakmran.sterling.SpotbugsSettings.Confidence.HIGH
            }
        }
        """;

    assertThat(fixture(sterling + PRINT_LEVELS).build("printLevels").getOutput())
        .contains("SPOTBUGS MIN HIGH");
    assertThat(
            fixture(
                    sterling
                        + "spotbugs { effort = com.github.spotbugs.snom.Effort.LESS }"
                        + PRINT_LEVELS)
                .build("printLevels")
                .getOutput())
        .contains("SPOTBUGS LESS HIGH");
  }

  @Test
  void usesThePinnedSpotbugsEngine() {
    BuildResult result =
        fixture("")
            .build("dependencyInsight", "--configuration", "spotbugs", "--dependency", "spotbugs");

    assertThat(result.getOutput())
        .contains("com.github.spotbugs:spotbugs:" + System.getProperty("sterling.spotbugsVersion"));
  }
}
