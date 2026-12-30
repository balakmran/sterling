package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static dev.balakmran.sterling.Samples.BUILD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** stlBugs failing only on SpotBugs findings on the code changed since a git reference. */
class NewCodeBugsTest {
  private static final String SPOTBUGS = ":spotbugsMain";
  private static final String NEW_CODE = ":stlBugsNewCode";
  private static final String SUMMARY = ":stlBugsSummary";
  private static final String FINDINGS = "build/sterling/findings.json";
  private static final String OLD = "src/main/java/app/Old.java";
  private static final String FROM_MAIN = "sterling { spotbugs { newCodeFrom = \"main\" } }\n";

  // A finding on a line of length(), and one on the field, which has no lines: SE_BAD_FIELD.
  private static final String OLD_FINDINGS =
      """
      package app;

      import java.io.Serializable;
      import java.util.Optional;

      public class Old implements Serializable {
        private static final long serialVersionUID = 1L;
        private final Optional<String> lock = Optional.of("");

        public int length() {
          String text = null;
          return text.length();
        }

        public int hash() {
          return lock.hashCode();
        }
      }
      """;

  // Only the finding on a line.
  private static final String ONE_FINDING =
      """
      package app;

      public class Old {
        public int length() {
          String text = null;
          return text.length();
        }

        public int one() {
          return 1;
        }
      }
      """;

  @TempDir Path dir;

  private static String script(String settings) {
    return BUILD
        + """
        sterling {
            format { enabled = false }
            coverage { enabled = false }
            errorProne { enabled = false }
        }

        """
        + settings;
  }

  // One old class on main, and a feature branch from it.
  private Fixture project(GitRepo repo, String old, String settings) {
    Fixture fixture = new Fixture(dir).file("build.gradle.kts", script(settings));
    repo.write(".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\n")
        .write(OLD, old)
        .commitAll("base")
        .branch("feature");
    return fixture;
  }

  private static String bad(String name) {
    return "package app;\n\npublic class "
        + name
        + " {\n  public int length() {\n    String text = null;\n    return text.length();\n  }\n}\n";
  }

  @Test
  void oldFindingsPassAndOnesOnChangedCodeFail() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, OLD_FINDINGS, FROM_MAIN);

      BuildResult old = fixture.build("stlCheck");

      assertThat(outcome(old, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(old, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(old, SUMMARY)).isNull();
      assertThat(old.getOutput())
          .containsPattern(
              "New code since main \\(merge base [0-9a-f]{7}\\): no findings\\. \\d+ elsewhere, in "
                  + FINDINGS);
      assertThat(fixture.read(FINDINGS))
          .containsPattern(
              "\"rule\":\"NP_ALWAYS_NULL\",\"severity\":\"warning\"[^}]*\"newCode\":false,"
                  + "\"helpUri\":\"https://spotbugs[^\"]*#np-always-null\"")
          .containsPattern("\"rule\":\"SE_BAD_FIELD\",\"severity\":\"warning\"");

      // Untracked, then committed with nothing to run again.
      fixture.file("src/main/java/app/New.java", bad("New"));
      BuildResult untracked = fixture.buildAndFail("stlCheck");
      assertThat(outcome(untracked, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(untracked, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(untracked.getOutput())
          .contains("src/main/java/app/New.java:6 [SpotBugs:NP_ALWAYS_NULL] ")
          .doesNotContain(OLD + ":")
          .contains("1 finding on code changed since main fails the gate.");
      assertThat(fixture.read(FINDINGS))
          .containsPattern(
              "\"severity\":\"error\",\"file\":\"src/main/java/app/New.java\"[^}]*\"newCode\":true");

      repo.commitAll("a finding");
      BuildResult committed = fixture.buildAndFail("stlCheck");
      assertThat(outcome(committed, SPOTBUGS)).isEqualTo(TaskOutcome.UP_TO_DATE);
      assertThat(outcome(committed, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(committed.getOutput()).contains("Reusing configuration cache");

      // A change elsewhere in the class: the field's finding counts, the method's doesn't.
      fixture.file("src/main/java/app/New.java", "package app;\n\npublic class New {}\n");
      fixture.file(
          OLD, OLD_FINDINGS.replace("return lock.hashCode()", "return 1 + lock.hashCode()"));
      BuildResult elsewhere = fixture.buildAndFail("stlBugs");
      assertThat(elsewhere.getOutput())
          .contains("[SpotBugs:SE_BAD_FIELD]")
          .doesNotContain("[SpotBugs:NP_ALWAYS_NULL]");
    }
  }

  @Test
  void aChangeInsideAFindingsMethodDoesntCountUnlessItsLinesChanged() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, ONE_FINDING, FROM_MAIN);
      fixture.file(OLD, ONE_FINDING.replace("return 1;", "return 2;"));

      assertThat(outcome(fixture.build("stlBugs"), NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);

      fixture.file(OLD, ONE_FINDING.replace("return text.length();", "return 1 + text.length();"));
      assertThat(fixture.buildAndFail("stlBugs").getOutput())
          .contains(OLD + ":6 [SpotBugs:NP_ALWAYS_NULL] ");
    }
  }

  @Test
  void aSourceWithDoubledCarriageReturnsIsntSkipped() {
    // Git takes such a file for binary. The compiler ends two lines at each, so line 6 is 11.
    String old = ONE_FINDING.replace("\n", "\r\r\n");
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, old, FROM_MAIN);
      fixture.file(OLD, old.replace("return 1;", "return 2;"));
      assertThat(outcome(fixture.build("stlBugs"), NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);

      fixture.file(OLD, old.replace("return text.length();", "return 1 + text.length();"));
      assertThat(fixture.buildAndFail("stlBugs").getOutput())
          .contains(OLD + ":11 [SpotBugs:NP_ALWAYS_NULL] ");
    }
  }

  @Test
  void anyOfAFindingsLinesCountsNotOnlyTheOnePrinted() {
    String old =
        """
        package app;

        public class Old {
          public int length(String text) {
            System.nanoTime();
            if (text == null) {
              Thread.yield();
            }
            return text.length();
          }
        }
        """;
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, old, FROM_MAIN);
      fixture.file(OLD, old.replace("nanoTime", "currentTimeMillis"));
      assertThat(fixture.build("stlBugs").getOutput()).contains(": no findings. 1 elsewhere, in ");

      // Where SpotBugs knows that it's null.
      fixture.file(OLD, old.replace("yield", "onSpinWait"));
      assertThat(fixture.buildAndFail("stlBugs").getOutput())
          .contains(OLD + ":9 [SpotBugs:NP_NULL_ON_SOME_PATH] ");
    }
  }

  @Test
  void aBaselineAndIgnoreFailuresStillWorkAndTurningTheSettingOffFailsAgain() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, ONE_FINDING, FROM_MAIN);
      fixture.file("src/main/java/app/New.java", bad("New"));
      for (String ignored :
          new String[] {
            "tasks.spotbugsMain { ignoreFailures = true }\n", "spotbugs { ignoreFailures = true }\n"
          }) {
        fixture.file("build.gradle.kts", script(FROM_MAIN + ignored));
        BuildResult reported = fixture.build("stlBugs");
        assertThat(outcome(reported, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(reported.getOutput())
            .contains("src/main/java/app/New.java:6 [SpotBugs:NP_ALWAYS_NULL] ");
      }

      String baseline = "sterling { spotbugs { baselineFile = file(\"baseline.xml\") } }\n";
      fixture.file("build.gradle.kts", script(FROM_MAIN + baseline));
      fixture.build("stlBugsBaseline");
      assertThat(outcome(fixture.build("stlBugs"), NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);

      fixture.file("build.gradle.kts", script(FROM_MAIN));
      fixture.file("src/main/java/app/New.java", "package app;\n\npublic class New {}\n");
      fixture.build("stlBugs");
      fixture.file("build.gradle.kts", script(""));
      BuildResult off = fixture.buildAndFail("stlBugs");
      assertThat(outcome(off, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(off, NEW_CODE)).isNull();
    }
  }

  @Test
  void aSpotbugsRunThatCrashesStillFailsAndIsRunAgain() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, ONE_FINDING, FROM_MAIN);
      fixture.build("stlBugs");

      // A JVM that can't start: the last run's report must not pass for this one's.
      fixture.file(
          "build.gradle.kts",
          script(FROM_MAIN + "spotbugs { jvmArgs = listOf(\"-XX:NoSuch\") }\n"));
      for (int run = 1; run <= 2; run++) {
        BuildResult crashed = fixture.buildAndFail("stlBugs");

        assertThat(outcome(crashed, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
        assertThat(crashed.getOutput()).contains("SpotBugs failed before it wrote a report");
      }
    }
  }

  @Test
  void aReportSpotbugsCantWriteStillFails() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, ONE_FINDING, FROM_MAIN);
      fixture.file("broken.xsl", "<not-a-stylesheet/>\n");
      fixture.file(
          "build.gradle.kts",
          script(
              FROM_MAIN
                  + "tasks.spotbugsMain {\n"
                  + "  reports.named(\"html\") { setStylesheet(resources.text.fromFile(\"broken.xsl\")) }\n"
                  + "}\n"));

      BuildResult result = fixture.buildAndFail("stlBugs");

      assertThat(outcome(result, SPOTBUGS)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput()).containsPattern("SpotBugs couldn't write \\S+\\.html\\.");
    }
  }

  @Test
  void anOldFindingInAnotherLanguagesSourcesDoesntCount() {
    try (GitRepo repo = new GitRepo(dir)) {
      // Groovy's joint compilation takes Java sources too.
      Fixture fixture = project(repo, "package app;\n\npublic class Old {}\n", "");
      fixture.file(
          "build.gradle.kts",
          script(FROM_MAIN).replace("    java\n", "    groovy\n")
              + "dependencies { implementation(localGroovy()) }\n");
      String path = "src/main/groovy/app/Joint.java";
      repo.write(path, bad("Joint")).commitAll("joint").branch("later");
      fixture.file(
          "build.gradle.kts", fixture.read("build.gradle.kts").replace("\"main\"", "\"feature\""));

      assertThat(fixture.build("stlBugs").getOutput()).contains(": no findings. 1 elsewhere, in ");

      fixture.file(path, bad("Joint").replace("return text", "return 1 + text"));
      fixture.buildAndFail("stlBugs");
      assertThat(fixture.read(FINDINGS))
          .containsPattern("\"file\":\"" + path + "\",\"line\":6[^}]*\"newCode\":true");
    }
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aProjectReachedThroughASymbolicLinkIsCompared(@TempDir Path elsewhere) throws IOException {
    try (GitRepo repo = new GitRepo(dir)) {
      project(repo, ONE_FINDING, FROM_MAIN).file("src/main/java/app/New.java", bad("New"));
      Path link = Files.createSymbolicLink(elsewhere.resolve("link"), dir);

      assertThat(new Fixture(link).buildAndFail("stlBugs").getOutput())
          .contains("src/main/java/app/New.java:6 [SpotBugs:NP_ALWAYS_NULL] ")
          .contains(": 1 finding. 1 elsewhere, in ");
    }
  }

  @Test
  void aReferenceGitCantFindFailsEvenWithoutClassesAndAnEmptyOneNamesTheSetting() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, ONE_FINDING, FROM_MAIN.replace("main", "origin/mian"));

      BuildResult missing = fixture.buildAndFail("stlBugs");
      assertThat(outcome(missing, SPOTBUGS)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(missing.getOutput())
          .contains("sterling.spotbugs.newCodeFrom is origin/mian, which git can't find");
      assertThat(fixture.read(FINDINGS))
          .containsPattern("\"severity\":\"error\"[^}]*\"newCode\":null");

      fixture.file(OLD, "package app;\n");
      fixture.build("clean");
      BuildResult noClasses = fixture.buildAndFail("stlBugs");
      assertThat(outcome(noClasses, SPOTBUGS)).isEqualTo(TaskOutcome.NO_SOURCE);
      assertThat(outcome(noClasses, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);

      fixture.file("build.gradle.kts", script(FROM_MAIN));
      assertThat(outcome(fixture.build("stlBugs"), NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);

      fixture.file("build.gradle.kts", script(FROM_MAIN.replace("main", "")));
      assertThat(fixture.buildAndFail("stlBugs").getOutput())
          .contains("sterling.spotbugs.newCodeFrom must not be empty");
    }
  }

  @Test
  void withSpotbugsOffNeitherTaskRuns() {
    try (GitRepo repo = new GitRepo(dir)) {
      BuildResult result =
          project(repo, ONE_FINDING, FROM_MAIN + "sterling { spotbugs { enabled = false } }\n")
              .build("stlBugs");

      assertThat(outcome(result, SPOTBUGS)).isNull();
      assertThat(outcome(result, NEW_CODE)).isNull();
    }
  }

  @Test
  void isolatedProjectsGiveTheSameVerdict() {
    assumeTrue(Fixture.supportsIsolatedProjects());
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = new Fixture(dir);
      repo.write(".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\n")
          .write(
              "settings.gradle.kts",
              fixture.read("settings.gradle.kts") + "\ninclude(\"core\", \"app\")\n")
          .write("core/build.gradle.kts", script(FROM_MAIN))
          .write("app/build.gradle.kts", script(FROM_MAIN))
          .write("core/" + OLD, ONE_FINDING)
          .write("app/" + OLD, ONE_FINDING)
          .commitAll("base")
          .branch("feature");
      fixture.buildIsolated("stlBugs");

      fixture.file("app/src/main/java/app/New.java", bad("New"));

      BuildResult result = fixture.buildIsolatedAndFail("stlBugs", "--continue");
      assertThat(outcome(result, ":core" + NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(result, ":app" + NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
    }
  }
}
