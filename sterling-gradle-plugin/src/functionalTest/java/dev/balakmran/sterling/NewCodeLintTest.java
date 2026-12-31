package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static dev.balakmran.sterling.Samples.BUILD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** stlLint failing only on compile findings on the lines changed since a git reference. */
class NewCodeLintTest {
  private static final String LINT = ":stlLint";
  private static final String NEW_CODE = ":stlLintNewCode";
  private static final String COMPILE = ":compileJava";
  private static final String OLD = "src/main/java/app/Old.java";
  private static final String FINDINGS = "build/sterling/findings.json";
  private static final String FROM_MAIN = "sterling { errorProne { newCodeFrom = \"main\" } }\n";

  // One Error Prone error, one NullAway error, one Error Prone warning, one javac warning.
  private static final String OLD_FINDINGS =
      """
      package app;

      import java.util.List;
      import org.jspecify.annotations.Nullable;

      public class Old {
        private int x;

        public void assign(int x) {
          x = x;
        }

        public int length(@Nullable String text) {
          return text.length();
        }

        public String toString() {
          return "old" + x;
        }

        public List<String> raw(List<?> values) {
          return (List<String>) values;
        }
      }
      """;

  private static final String MARKED =
      "@NullMarked\npackage app;\n\nimport org.jspecify.annotations.NullMarked;\n";

  @TempDir Path dir;

  private static String script(String settings) {
    return BUILD
        + """
        sterling {
            format { enabled = false }
            coverage { enabled = false }
            spotbugs { enabled = false }
        }

        tasks.withType<JavaCompile>().configureEach { options.compilerArgs.add("-Xlint:unchecked") }

        """
        + settings;
  }

  // Old findings on main, and a feature branch from it.
  private Fixture project(GitRepo repo, String settings) {
    Fixture fixture = new Fixture(dir).file("build.gradle.kts", script(settings));
    repo.write(".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\ncache/\n")
        .write("src/main/java/app/package-info.java", MARKED)
        .write(OLD, OLD_FINDINGS)
        .commitAll("base")
        .branch("feature");
    return fixture;
  }

  private static String classWith(String name, String body) {
    return "package app;\n\npublic class " + name + " {\n" + body + "}\n";
  }

  // The line of findings.json's entry for a rule in a file.
  private static String entry(Fixture fixture, String rule, String file) {
    for (String entry : fixture.read(FINDINGS).split("(?=\\{\"tool\")", -1)) {
      if (entry.contains("\"rule\":\"" + rule + "\"") && entry.contains(file)) {
        return entry;
      }
    }
    throw new AssertionError("No " + rule + " in " + file + ":\n" + fixture.read(FINDINGS));
  }

  @Test
  void oldFindingsPassAndANewOneFailsUncommittedUntrackedAndCommitted() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN);

      BuildResult old = fixture.build("stlCheck");

      assertThat(outcome(old, NEW_CODE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(old.getOutput())
          .containsPattern(
              "New code since main \\(merge base [0-9a-f]{7}\\): no findings\\. 2 elsewhere, in "
                  + FINDINGS);
      assertThat(entry(fixture, "SelfAssignment", "Old.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":false", "bugpattern/SelfAssignment");
      assertThat(entry(fixture, "NullAway", "Old.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":false", "Error-Messages");
      assertThat(entry(fixture, "unchecked", "Old.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":false", "\"helpUri\":null");

      // Untracked.
      String self = classWith("New", "  void set(int y) {\n    y = y;\n  }\n");
      fixture.file("src/main/java/app/New.java", self);
      BuildResult untracked = fixture.buildAndFail("stlCheck");

      assertThat(outcome(untracked, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(untracked, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(untracked.getOutput())
          .contains("src/main/java/app/New.java:5 [ErrorProne:SelfAssignment] ")
          .contains("1 finding on code changed since main fails the gate.")
          .doesNotContain("Old.java:14 [NullAway:NullAway]");
      assertThat(entry(fixture, "SelfAssignment", "New.java"))
          .contains("\"severity\":\"error\"", "\"newCode\":true");

      // Committed: the compile is up to date, and the verdict is the same.
      repo.commitAll("a new finding");
      BuildResult committed = fixture.buildAndFail("stlCheck");

      assertThat(outcome(committed, COMPILE)).isEqualTo(TaskOutcome.UP_TO_DATE);
      assertThat(outcome(committed, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(committed.getOutput()).contains("Reusing configuration cache");

      // An uncommitted edit of an old file, with a NullAway error.
      fixture.file("src/main/java/app/New.java", classWith("New", ""));
      fixture.file(
          OLD,
          OLD_FINDINGS.replace(
              "return \"old\" + x;",
              "return \"old\" + x + length(null) + hash(null);\n"
                  + "  }\n\n  static int hash(@Nullable Object o) {\n    return o.hashCode();"));
      BuildResult edited = fixture.buildAndFail("stlLint");

      assertThat(edited.getOutput())
          .contains(OLD + ":22 [NullAway:NullAway] ")
          .contains(": 1 finding. 2 elsewhere, in ");
    }
  }

  @Test
  void theVerdictFollowsTheReferenceWhenTheCompileIsUpToDateOrCached() throws IOException {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              repo,
              "sterling { errorProne { newCodeFrom = providers.gradleProperty(\"ref\") } }\n");
      Files.writeString(
          dir.resolve("settings.gradle.kts"),
          "\nbuildCache { local { directory = file(\"cache\") } }\n",
          java.nio.file.StandardOpenOption.APPEND);
      repo.write(
              "src/main/java/app/New.java",
              classWith("New", "  void set(int y) {\n    y = y;\n  }\n"))
          .commitAll("a finding")
          .branch("later");

      assertThat(outcome(fixture.build("stlLint", "-Pref=feature", "--build-cache"), LINT))
          .isEqualTo(TaskOutcome.SUCCESS);

      BuildResult upToDate = fixture.buildAndFail("stlLint", "-Pref=main", "--build-cache");
      assertThat(outcome(upToDate, COMPILE)).isEqualTo(TaskOutcome.UP_TO_DATE);
      assertThat(outcome(upToDate, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);

      BuildResult cached = fixture.buildAndFail("clean", "stlLint", "-Pref=main", "--build-cache");
      assertThat(outcome(cached, COMPILE)).isEqualTo(TaskOutcome.FROM_CACHE);
      assertThat(outcome(cached, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);

      // From the cache, the compile's own -Werror is still known.
      fixture.file(
          "build.gradle.kts",
          script(FROM_MAIN) + "tasks.compileJava { options.compilerArgs.add(\"-Werror\") }\n");
      fixture.file(
          "src/main/java/app/New.java",
          classWith("New", "  public String toString() {\n    return \"\";\n  }\n"));
      fixture.buildAndFail("stlLint", "--build-cache");
      BuildResult own = fixture.buildAndFail("clean", "stlLint", "--build-cache");
      assertThat(outcome(own, COMPILE)).isEqualTo(TaskOutcome.FROM_CACHE);
      assertThat(own.getOutput()).contains("app/New.java:4 [ErrorProne:MissingOverride] ");
    }
  }

  @Test
  void aNewFieldAndADeletedCheckFailOnOldLinesAndARemoteEffectDoesnt() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN);
      String holder =
          """
          package app;

          import org.jspecify.annotations.Nullable;

          public class Holder {
            public Holder() {
              System.nanoTime();
            }

            public String name() {
              return "name";
            }

            public int caller() {
              return name().length();
            }

            public int near(@Nullable String text) {
              if (text == null) return 0;
              return text.length();
            }

            public int far(@Nullable String text) {
              if (text == null) return 0;
              int one = 1;
              int two = 2;
              return one + two + text.length();
            }
          }
          """;
      String path = "src/main/java/app/Holder.java";
      repo.write(path, holder).commitAll("holder").branch("change");
      fixture.file("build.gradle.kts", script(FROM_MAIN.replace("main", "feature")));

      // NullAway reports the constructor, and names the field's line.
      fixture.file(
          path,
          holder.replace("  public Holder()", "  private String field;\n\n  public Holder()"));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":8 [NullAway:NullAway] ")
          .contains("(line 6)");

      // The finding is at the old caller: the documented gap.
      fixture.file(path, holder.replace("public String name", "public @Nullable String name"));
      fixture.build("stlLint");
      assertThat(entry(fixture, "NullAway", "Holder.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":false");

      int near = holder.indexOf("    if (text == null)");
      fixture.file(
          path, holder.substring(0, near) + holder.substring(holder.indexOf('\n', near) + 1));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":19 [NullAway:NullAway] ");

      int far = holder.lastIndexOf("    if (text == null)");
      fixture.file(
          path, holder.substring(0, far) + holder.substring(holder.indexOf('\n', far) + 1));
      fixture.build("stlLint");
      assertThat(entry(fixture, "NullAway", "Holder.java")).contains("\"newCode\":false");
    }
  }

  @Test
  void aFieldBelowItsAnnotationThatNothingInitializesAnyMoreFails() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN.replace("main", "feature"));
      String entity =
          """
          package app;

          public class Entity {
            @SuppressWarnings("unused")
            private String label = "";

            private String old;

            public Entity() {}
          }
          """;
      String path = "src/main/java/app/Entity.java";
      repo.write(path, entity).commitAll("entity").branch("change");

      // NullAway names line 4, the annotation's, and the edit is on line 5.
      fixture.file(path, entity.replace("label = \"\";", "label;"));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":9 [NullAway:NullAway] ")
          .contains("(line 4)");

      // An edit to the field with the initializer leaves the old finding old.
      fixture.file(path, entity.replace("label = \"\";", "label = \"new\";"));
      fixture.build("stlLint");
      assertThat(entry(fixture, "NullAway", "Entity.java")).contains("\"newCode\":false");
    }
  }

  @Test
  void anAnnotationChangedAboveTheNameThatNullAwayReportsFails() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN.replace("main", "feature"));
      String job =
          """
          package app;

          import org.jspecify.annotations.Nullable;

          public class Job implements Named {
            @Nullable
            @SuppressWarnings("unused")
            @Deprecated
            private String label;

            @Override
            @Deprecated
            public String get() {
              return "";
            }
          }
          """;
      String path = "src/main/java/app/Job.java";
      repo.write(
              "src/main/java/app/Named.java",
              "package app;\n\ninterface Named {\n  String get();\n}\n")
          .write(path, job)
          .commitAll("job")
          .branch("change");
      fixture.build("stlLint");

      fixture.file(path, job.replaceFirst("  @Nullable\n", ""));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":8 [NullAway:NullAway] @NonNull field 'label' not initialized");

      fixture.file(path, job.replace("  @Override\n", "  @Nullable\n  @Override\n"));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":14 [NullAway:NullAway] method returns @Nullable, but superclass");
    }
  }

  @Test
  void aNullInTheLastBranchOfAnOldAssignmentOrReturnFails() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN.replace("main", "feature"));
      String side =
          """
          package app;

          public class Side {
            private final String name;

            public Side(int code) {
              this.name =
                  switch (code) {
                    case 1 -> "north";
                    default -> "unknown";
                  };
            }

            public String of(int code) {
              return switch (code) {
                case 1 -> "north" + name;
                default -> "none";
              };
            }
          }
          """;
      String path = "src/main/java/app/Side.java";
      repo.write(path, side).commitAll("side").branch("change");

      fixture.file(path, side.replace("\"unknown\"", "null"));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":7 [NullAway:NullAway] assigning @Nullable expression");

      fixture.file(path, side.replace("\"none\"", "null"));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":15 [NullAway:NullAway] returning @Nullable expression");
    }
  }

  @Test
  void deletingAWholeMemberAboveAnOldFindingsFieldLeavesItOld() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN.replace("main", "feature"));
      String unused = "  private int unused = 1;\n\n";
      String entity =
          classWith(
              "Entity",
              unused + "  @Deprecated\n  @SuppressWarnings(\"unused\")\n  private String owner;\n");
      String path = "src/main/java/app/Entity.java";
      repo.write(path, entity).commitAll("entity").branch("change");

      fixture.file(path, entity.replace(unused, ""));
      fixture.build("stlLint");

      assertThat(entry(fixture, "NullAway", "Entity.java")).contains("\"newCode\":false");
    }
  }

  @Test
  void aNewFindingInASubmoduleFailsAndItsOldOnesPass() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(
              repo,
              FROM_MAIN.replace("main", "feature")
                  + "sourceSets.main { java.srcDir(\"shared/java\") }\n");
      String path = "shared/java/shared/Shared.java";
      String old = "  public boolean old(Integer a) {\n    return a.equals(a);\n  }\n";
      String shared = "package shared;\n\npublic class Shared {\n" + old + "}\n";
      try (GitRepo submodule = new GitRepo(dir.resolve("shared"))) {
        submodule.write("java/shared/Shared.java", shared).commitAll("shared");
        repo.commitAll("add the submodule").branch("change");

        fixture.build("stlLint");
        assertThat(entry(fixture, "SelfEquals", path)).contains("\"newCode\":false");

        fixture.file(path, shared.replace(old, old + old.replace("old", "added")));
        assertThat(fixture.buildAndFail("stlLint").getOutput())
            .contains(path + ":8 [ErrorProne:SelfEquals] ")
            .doesNotContain(path + ":5 [ErrorProne:SelfEquals] ");

        submodule.commitAll("add another");
        repo.commitAll("bump the submodule");
        assertThat(fixture.buildAndFail("stlLint").getOutput())
            .contains(path + ":8 [ErrorProne:SelfEquals] ");
      }
    }
  }

  @Test
  void aNewFindingStillFailsAfterItsFileMovesToAnotherSourceDirectory() throws IOException {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture =
          project(repo, FROM_MAIN + "sourceSets.main { java.srcDir(\"src/more/java\") }\n");
      String set = classWith("New", "  void set(int y) {\n    y = y;\n  }\n");
      fixture.file("src/main/java/app/New.java", set);
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains("src/main/java/app/New.java:5 [ErrorProne:SelfAssignment] ");

      Path to = dir.resolve("src/more/java/app/New.java");
      Files.createDirectories(to.getParent());
      Files.move(dir.resolve("src/main/java/app/New.java"), to);
      BuildResult moved = fixture.buildAndFail("stlLint");

      // Gradle knows a source by its path in its source directory, so nothing changed for it.
      assertThat(outcome(moved, COMPILE)).isEqualTo(TaskOutcome.UP_TO_DATE);
      assertThat(moved.getOutput())
          .contains("src/more/java/app/New.java:5 [ErrorProne:SelfAssignment] ");
      assertThat(entry(fixture, "SelfAssignment", "src/more/java/app/New.java"))
          .contains("\"newCode\":true");
    }
  }

  @Test
  void whatFailsOnANewLineFollowsTheProfileAndTheChecksSeverities() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN);
      String path = "src/main/java/app/New.java";

      // A warning, and a check that's off by default turned on as one in the tool's own options.
      fixture.file(path, classWith("New", "  public String toString() {\n    return \"\";\n  }\n"));
      fixture.build("stlLint");
      assertThat(entry(fixture, "MissingOverride", "New.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":true");

      // On STRICT the new warning fails, and none of the old findings does.
      BuildResult strict = fixture.buildAndFail("stlLint", "-Psterling.profile=strict");
      assertThat(outcome(strict, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(strict.getOutput())
          .contains(path + ":4 [ErrorProne:MissingOverride] ")
          .contains(": 1 finding. ");

      String print =
          classWith(
              "New",
              "  void print(Integer a, Integer b) {\n"
                  + "    System.out.println(\"\");\n"
                  + "    boolean same = a == b;\n  }\n");
      fixture.file(path, print);
      fixture.file(
          "build.gradle.kts",
          script(
              FROM_MAIN
                  + "sterling { errorProne { warn(\"BoxedPrimitiveEquality\"); error(\"SystemOut\") } }\n"));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":5 [ErrorProne:SystemOut] ")
          .doesNotContain("[ErrorProne:BoxedPrimitiveEquality]");

      fixture.file(
          "build.gradle.kts",
          "import net.ltgt.gradle.errorprone.errorprone\n\n"
              + script(FROM_MAIN)
              + "sterling { errorProne { warn(\"BoxedPrimitiveEquality\") } }\n"
              + "tasks.compileJava { options.errorprone.warn(\"SystemOut\") }\n");
      fixture.build("stlLint");
      assertThat(entry(fixture, "SystemOut", "New.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":true");
    }
  }

  @Test
  void aSeverityOnTheToolsOwnOptionsDecidesOnNewCodeAndNeverOnOld() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN);
      String path = "src/main/java/app/New.java";
      fixture.file(
          path,
          "package app;\n\nimport org.jspecify.annotations.Nullable;\n\npublic class New {\n"
              + "  int length(@Nullable String text) {\n    return text.length();\n  }\n\n"
              + "  @Override\n  public String toString() {\n    return \"\";\n  }\n}\n");
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains(path + ":7 [NullAway:NullAway] ");

      // A warning there passes, as it does without newCodeFrom.
      fixture.file("build.gradle.kts", withOptions("warn(\"NullAway\")"));
      fixture.build("stlLint");
      assertThat(entry(fixture, "NullAway", "New.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":true");

      // An error there fails on a new line only: Old's toString has the same finding.
      fixture.file(path, classWith("New", "  public String toString() {\n    return \"\";\n  }\n"));
      fixture.file("build.gradle.kts", withOptions("error(\"MissingOverride\")"));
      BuildResult error = fixture.buildAndFail("stlLint");
      assertThat(outcome(error, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(error.getOutput())
          .contains(path + ":4 [ErrorProne:MissingOverride] ")
          .contains(": 1 finding. 3 elsewhere, in ");

      fixture.file(path, classWith("New", "  void set(int y) {\n    y = y;\n  }\n"));
      fixture.file("build.gradle.kts", withOptions("allErrorsAsWarnings = true"));
      fixture.build("stlLint");
    }
  }

  private static String withOptions(String setting) {
    return "import net.ltgt.gradle.errorprone.errorprone\n\n"
        + script(FROM_MAIN)
        + "tasks.compileJava { options.errorprone { "
        + setting
        + " } }\n";
  }

  @Test
  void anOlderErrorPronesErrorsAreDemotedToo() {
    try (GitRepo repo = new GitRepo(dir)) {
      // Before 2.54, the flag for all errors doesn't reach a severity set by name.
      Fixture fixture =
          project(
              repo,
              FROM_MAIN
                  + "sterling { errorProne { error(\"MissingOverride\") } }\n"
                  + "dependencies { errorprone(\"com.google.errorprone:error_prone_core:2.53.0\") }\n");

      assertThat(fixture.build("stlLint").getOutput()).contains(": no findings. 3 elsewhere, in ");
    }
  }

  @Test
  void formattingInTheSameBuildDoesntHideANewFinding() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN + "sterling { format { enabled = true } }\n");
      // Formatted, the finding's line is an unchanged one: the blank lines before it are gone.
      String unformatted =
          OLD_FINDINGS.replace(
              "  private int x;\n",
              "  private int x;\n" + "\n".repeat(8) + "  void set(int y) {\n    y = y;\n  }\n");
      fixture.file(OLD, unformatted);

      BuildResult result = fixture.buildAndFail("stlFmt", "stlLint");

      assertThat(outcome(result, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput()).contains(OLD + ":17 [ErrorProne:SelfAssignment] ");
      assertThat(entry(fixture, "SelfAssignment", OLD + "\",\"line\":17"))
          .contains("\"newCode\":true");
    }
  }

  @Test
  void javacWarningsFailOnNewLinesOnlyWhileWarningsAreErrors() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN);
      String raw =
          "package app;\n\nimport java.util.List;\n\npublic class New {\n"
              + "  List<String> cast(List<?> values) {\n    return (List<String>) values;\n  }\n}\n";
      String werror = "tasks.compileJava { options.compilerArgs.add(\"-Werror\") }\n";

      // Old ones pass, with the project's own -Werror too, on every profile.
      fixture.file("build.gradle.kts", script(FROM_MAIN + werror));
      for (String profile : new String[] {"lenient", "standard", "strict"}) {
        fixture.build("stlLint", "-Psterling.profile=" + profile);
      }

      fixture.file("src/main/java/app/New.java", raw);
      BuildResult own = fixture.buildAndFail("stlLint", "-Psterling.profile=lenient");
      assertThat(outcome(own, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(own.getOutput()).contains("src/main/java/app/New.java:7 [javac:unchecked] ");
      // The compile's own -Werror is still known once it's up to date.
      BuildResult again = fixture.buildAndFail("stlLint", "-Psterling.profile=lenient");
      assertThat(outcome(again, COMPILE)).isEqualTo(TaskOutcome.UP_TO_DATE);

      fixture.file("build.gradle.kts", script(FROM_MAIN));
      fixture.build("stlLint");
      assertThat(fixture.buildAndFail("stlLint", "-Psterling.profile=strict").getOutput())
          .contains("src/main/java/app/New.java:7 [javac:unchecked] ");
      BuildResult lenient = fixture.build("stlLint", "stlInfo", "-Psterling.profile=lenient");
      assertThat(lenient.getOutput())
          .contains("newCodeFrom main has no effect while errors are warnings");
    }
  }

  @Test
  void aCompileErrorOnAnOldLineStillFailsAndIsAnErrorInTheFindingsFile() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN);
      // Broken by a removed method: its old caller doesn't compile.
      String used = classWith("Used", "  static void gone() {}\n");
      repo.write("src/main/java/app/Used.java", used)
          .write(
              "src/main/java/app/Caller.java",
              classWith("Caller", "  void c() {\n    Used.gone();\n  }\n"))
          .commitAll("caller")
          .branch("change");
      fixture.file("build.gradle.kts", script(FROM_MAIN.replace("main", "feature")));
      fixture.file("src/main/java/app/Used.java", classWith("Used", ""));

      for (String profile : new String[] {"standard", "strict"}) {
        BuildResult result = fixture.buildAndFail("stlLint", "-Psterling.profile=" + profile);

        assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.FAILED);
        assertThat(fixture.read(FINDINGS))
            .containsPattern(
                "\"severity\":\"error\",\"file\":\"src/main/java/app/Caller.java\",\"line\":5,"
                    + "[^}]*\"newCode\":false");
      }
    }
  }

  @Test
  void aModuleWithOldErrorsDoesntStopTheOneThatDependsOnItAndTestCodeCounts() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = modules(repo);

      BuildResult result = fixture.build("stlLint");
      assertThat(outcome(result, ":core:stlLintNewCode")).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(result, ":app:compileJava")).isEqualTo(TaskOutcome.SUCCESS);

      fixture.file(
          "app/src/test/java/app/AppTest.java",
          classWith("AppTest", "  void set(int y) {\n    y = y;\n  }\n"));
      BuildResult test = fixture.buildAndFail("stlLint", "--continue");
      assertThat(outcome(test, ":core:stlLintNewCode")).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(test, ":app:stlLintNewCode")).isEqualTo(TaskOutcome.FAILED);
      assertThat(test.getOutput())
          .contains("app/src/test/java/app/AppTest.java:5 [ErrorProne:SelfAssignment] ");
    }
  }

  @Test
  void aSourceWrittenDuringTheBuildCountsThoughAnotherModuleComparedFirst() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = modules(repo);
      fixture
          .file("app/template/New.java", classWith("New", "  void set(int y) {\n    y = y;\n  }\n"))
          .file(
              "app/build.gradle.kts",
              fixture.read("app/build.gradle.kts")
                  + """
                  val generate = tasks.register<Copy>("generate") {
                      mustRunAfter(":core:stlLintNewCode")
                      from("template")
                      into("src/main/java/app")
                  }

                  tasks.compileJava { dependsOn(generate) }
                  """);

      BuildResult result = fixture.buildAndFail(":core:stlLint", ":app:stlLint");

      assertThat(result.getTasks().stream().map(BuildTask::getPath))
          .containsSubsequence(":core:stlLintNewCode", ":app:generate", ":app:stlLintNewCode");
      assertThat(outcome(result, ":app:stlLintNewCode")).isEqualTo(TaskOutcome.FAILED);
      assertThat(result.getOutput())
          .contains("app/src/main/java/app/New.java:5 [ErrorProne:SelfAssignment] ");
    }
  }

  @Test
  void isolatedProjectsGiveTheSameVerdict() {
    assumeTrue(Fixture.supportsIsolatedProjects());
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = modules(repo);
      fixture.buildIsolated("stlLint");

      fixture.file(
          "app/src/main/java/app/New.java",
          classWith("New", "  void set(int y) {\n    y = y;\n  }\n"));

      assertThat(outcome(fixture.buildIsolatedAndFail("stlLint"), ":app:stlLintNewCode"))
          .isEqualTo(TaskOutcome.FAILED);
    }
  }

  // app depends on core, which has old errors.
  private Fixture modules(GitRepo repo) {
    Fixture fixture = new Fixture(dir);
    repo.write(".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\n")
        .write(
            "settings.gradle.kts",
            fixture.read("settings.gradle.kts") + "\ninclude(\"core\", \"app\")\n")
        .write("core/build.gradle.kts", script(FROM_MAIN))
        .write(
            "app/build.gradle.kts",
            script(FROM_MAIN) + "dependencies { implementation(project(\":core\")) }\n")
        .write("core/src/main/java/app/package-info.java", MARKED)
        .write("core/" + OLD, OLD_FINDINGS)
        .write("app/src/main/java/client/App.java", "package client;\n\npublic class App {}\n")
        .commitAll("base")
        .branch("feature");
    return fixture;
  }

  @Test
  void aReferenceGitCantReadFailsAndNamesTheSettingButStillWritesTheFindings() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN.replace("main", "origin/mian"));

      BuildResult missing = fixture.buildAndFail("stlLint");

      assertThat(outcome(missing, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
      assertThat(outcome(missing, NEW_CODE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(missing.getOutput())
          .contains("sterling.errorProne.newCodeFrom is origin/mian, which git can't find");
      assertThat(entry(fixture, "SelfAssignment", "Old.java"))
          .contains("\"severity\":\"error\"", "\"newCode\":null");
      assertThat(entry(fixture, "MissingOverride", "Old.java"))
          .contains("\"severity\":\"warning\"", "\"newCode\":null");

      // Nothing fails on LENIENT, so the reference isn't needed.
      fixture.build("stlLint", "-Psterling.profile=lenient");

      // It is once something could, though nothing does yet.
      fixture.file(OLD, classWith("Old", ""));
      for (String failing :
          new String[] {
            "options.compilerArgs.add(\"-Werror\")", "options.errorprone.error(\"DeadException\")",
          }) {
        fixture.file(
            "build.gradle.kts",
            "import net.ltgt.gradle.errorprone.errorprone\n\n"
                + script(FROM_MAIN.replace("main", "origin/mian"))
                + "tasks.compileJava { "
                + failing
                + " }\n");
        assertThat(fixture.buildAndFail("stlLint", "-Psterling.profile=lenient").getOutput())
            .contains("sterling.errorProne.newCodeFrom is origin/mian, which git can't find");
      }

      fixture.file("build.gradle.kts", script(FROM_MAIN.replace("main", " ")));
      assertThat(fixture.buildAndFail("stlLint").getOutput())
          .contains("sterling.errorProne.newCodeFrom must not be empty");
    }
  }

  @Test
  void withErrorProneOffTheSettingDoesNothingAndStrictStillFailsOnJavacWarnings() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN + "sterling { errorProne { enabled = false } }\n");

      // JSpecify is added with NullAway, so no source can use it here.
      fixture.file("src/main/java/app/package-info.java", "package app;\n");
      fixture.file(
          OLD,
          "package app;\n\nimport java.util.List;\n\npublic class Old {\n"
              + "  List<String> cast(List<?> values) {\n    return (List<String>) values;\n  }\n}\n");

      BuildResult standard = fixture.build("stlLint", "compileJava");
      assertThat(outcome(standard, NEW_CODE)).isNull();

      BuildResult strict =
          fixture.buildAndFail("stlLint", "compileJava", "-Psterling.profile=strict");
      assertThat(outcome(strict, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    }
  }

  @Test
  void turningTheSettingOffFailsAgainAndTheFindingsFileKnowsWhatWentStale() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = project(repo, FROM_MAIN);
      fixture.build("stlLint");

      fixture.file("build.gradle.kts", script(""));
      fixture.build("stlFindings");
      assertThat(entry(fixture, "SelfAssignment", "Old.java")).contains("\"stale\":true");
      assertThat(entry(fixture, "unchecked", "Old.java")).contains("\"stale\":false");

      BuildResult off = fixture.buildAndFail("stlLint");
      assertThat(outcome(off, COMPILE)).isEqualTo(TaskOutcome.FAILED);
      assertThat(outcome(off, NEW_CODE)).isNull();

      fixture.file("build.gradle.kts", script(FROM_MAIN));
      fixture.build("stlFindings");
      assertThat(entry(fixture, "SelfAssignment", "Old.java"))
          .contains("\"stale\":true", "\"newCode\":false");
      assertThat(outcome(fixture.build("stlLint"), COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    }
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aProjectReachedThroughASymbolicLinkIsCompared(@TempDir Path elsewhere) throws IOException {
    try (GitRepo repo = new GitRepo(dir)) {
      project(repo, FROM_MAIN)
          .file(
              "src/main/java/app/New.java",
              classWith("New", "  void set(int y) {\n    y = y;\n  }\n"));
      Path link = Files.createSymbolicLink(elsewhere.resolve("link"), dir);

      BuildResult result = new Fixture(link).buildAndFail("stlLint");

      assertThat(result.getOutput())
          .contains("src/main/java/app/New.java:5 [ErrorProne:SelfAssignment] ")
          .contains(": 1 finding. 2 elsewhere, in ");
    }
  }
}
