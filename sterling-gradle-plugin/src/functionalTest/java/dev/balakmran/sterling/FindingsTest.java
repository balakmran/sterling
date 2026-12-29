package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Compile findings in {@code build/sterling/findings.json}, across incremental compiles. */
class FindingsTest {
  private static final String COMPILE = ":compileJava";
  private static final String FILE = "build/sterling/findings.json";
  private static final String APP = "src/main/java/app/App.java";

  private static final String NULL_MARKED =
      """
      @NullMarked
      package app;

      import org.jspecify.annotations.NullMarked;
      """;

  // A NullAway finding on line 11, an Error Prone error on 15 and a javac [removal] on 19.
  private static final String THREE_FINDINGS =
      """
      package app;

      import org.jspecify.annotations.Nullable;

      public class App {
        static @Nullable String find() {
          return null;
        }

        public int length() {
          return find().length();
        }

        public void dead() {
          new IllegalStateException("x");
        }

        public void old() {
          Old.gone();
        }
      }
      """;

  private static final String OLD =
      """
      package app;

      public class Old {
        @Deprecated(forRemoval = true)
        public static void gone() {}
      }
      """;

  private static final String CLEAN = "package app;\n\npublic class Clean {}\n";

  // THREE_FINDINGS with its NullAway and Error Prone findings fixed: the [removal] on line 5.
  private static final String ONLY_REMOVAL =
      """
      package app;

      public class App {
        public void old() {
          Old.gone();
        }
      }
      """;

  private static final Pattern FINDING =
      Pattern.compile(
          "\\{\"tool\":\"([^\"]*)\",\"rule\":(?:null|\"([^\"]*)\"),\"severity\":\"([^\"]*)\","
              + "\"file\":(?:null|\"([^\"]*)\"),\"line\":(null|\\d+),"
              + "\"message\":\"(?:[^\"\\\\]|\\\\.)*\",\"task\":\"([^\"]*)\","
              + "\"stale\":(true|false),\"newCode\":(?:null|true|false),\"helpUri\":(?:null|\"https://[^\"]*\")}");

  @TempDir Path dir;

  private static String script(String settings) {
    return """
    plugins {
        java
        id("dev.balakmran.sterling")
    }

    repositories { mavenCentral() }

    sterling {
        coverage { enabled = false }
        spotbugs { enabled = false }
    }
    """
        + settings;
  }

  private Fixture fixture(String settings) {
    return fixture(dir, settings);
  }

  private static Fixture fixture(Path dir, String settings) {
    return new Fixture(dir)
        .file("build.gradle.kts", script(settings))
        .file("src/main/java/app/package-info.java", NULL_MARKED)
        .file(APP, THREE_FINDINGS)
        .file("src/main/java/app/Old.java", OLD)
        .file("src/main/java/app/Clean.java", CLEAN);
  }

  private static final String LENIENT =
      "sterling { profile = dev.balakmran.sterling.Profile.LENIENT }\n";

  /** Each finding as {@code tool rule severity file:line task}. */
  private static List<String> findings(Fixture fixture) {
    return findings(fixture.read(FILE));
  }

  /**
   * Each finding of a findings file as {@code tool rule severity file:line task}, with {@code
   * stale} after it when it is.
   */
  static List<String> findings(String json) {
    JsonSchemas.assertValid("findings.v1.schema.json", json);
    return json.lines()
        .filter(line -> line.startsWith("{\"tool\""))
        .map(line -> {
          Matcher matcher =
              FINDING.matcher(line.endsWith(",") ? line.substring(0, line.length() - 1) : line);
          assertThat(matcher.matches()).describedAs(line).isTrue();
          return String.join(
                  " ",
                  matcher.group(1),
                  String.valueOf(matcher.group(2)),
                  matcher.group(3),
                  matcher.group(4) + ":" + matcher.group(5),
                  matcher.group(6))
              + (matcher.group(7).equals("true") ? " stale" : "");
        })
        .toList();
  }

  @Test
  void lenientListsEveryCompileFindingAsAWarningWithARelativePath() {
    Fixture fixture = fixture(LENIENT);
    BuildResult result = fixture.build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":stlFindings")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture))
        .containsExactly(
            "NullAway NullAway warning " + APP + ":11 :compileJava",
            "ErrorProne DeadException warning " + APP + ":15 :compileJava",
            "javac removal warning " + APP + ":19 :compileJava");
    assertThat(fixture.read(FILE))
        .startsWith("{\"schemaVersion\":1,\"sterling\":\"")
        .contains("\"project\":\":\",\"profile\":\"LENIENT\"")
        .contains("\"message\":\"gone() in Old has been deprecated and marked for removal\"");
  }

  @Test
  void aFailedCompileStillWritesItsErrorsWithoutContinue() {
    Fixture fixture = fixture("");
    BuildResult result = fixture.buildAndFail("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, ":stlFindings")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture))
        .contains(
            "NullAway NullAway error " + APP + ":11 :compileJava",
            "ErrorProne DeadException error " + APP + ":15 :compileJava",
            "javac removal warning " + APP + ":19 :compileJava");
  }

  @Test
  void aWarningIsAnErrorWhileWarningsAreErrors() {
    Fixture fixture =
        fixture("sterling { errorProne { warningsAsErrors = true } }\n")
            .file(
                APP,
                "package app;\n\npublic class App {\n  void old() {\n    Old.gone();\n  }\n}\n");

    fixture.buildAndFail("compileJava");

    assertThat(findings(fixture)).containsExactly("javac removal error " + APP + ":5 :compileJava");
  }

  @Test
  void warningsAsErrorsStillReportsErrorProneAndNullAwayBesideAJavacWarning() {
    Fixture fixture = fixture("sterling { errorProne { warningsAsErrors = true } }\n");
    BuildResult result = fixture.buildAndFail("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("[NullAway]", "[DeadException]", "[removal]");
    assertThat(findings(fixture))
        .containsExactlyInAnyOrder(
            "NullAway NullAway error " + APP + ":11 :compileJava",
            "ErrorProne DeadException error " + APP + ":15 :compileJava",
            "javac removal error " + APP + ":19 :compileJava");
  }

  @Test
  void anIncrementalCompileKeepsTheFindingsOfFilesItDidNotRecompile() {
    Fixture fixture = fixture(LENIENT);
    fixture.build("compileJava");
    List<String> before = findings(fixture);

    fixture.file("src/main/java/app/Clean.java", CLEAN + "// edited\n");
    fixture.build("compileJava");

    assertThat(before).hasSize(3);
    assertThat(findings(fixture)).isEqualTo(before);
  }

  @Test
  void aFindingFollowsAChangeInAnotherFile() {
    String getter =
        """
        package app;

        public class G {
          public static %sString get() {
            return "x";
          }
        }
        """;
    String user =
        "package app;\n\npublic class U {\n  int f() {\n    return G.get().length();\n  }\n}\n";
    Fixture fixture =
        fixture(LENIENT)
            .file("src/main/java/app/G.java", getter.formatted(""))
            .file("src/main/java/app/U.java", user);
    fixture.build("compileJava");
    assertThat(findings(fixture)).noneMatch(finding -> finding.contains("U.java"));

    fixture.file(
        "src/main/java/app/G.java", getter.formatted("@org.jspecify.annotations.Nullable "));
    fixture.build("compileJava");
    assertThat(findings(fixture))
        .contains("NullAway NullAway warning src/main/java/app/U.java:5 :compileJava");

    fixture.file("src/main/java/app/G.java", getter.formatted(""));
    fixture.build("compileJava");
    assertThat(findings(fixture)).noneMatch(finding -> finding.contains("U.java"));
  }

  @Test
  void aDeletedSourcesFindingsGo() throws IOException {
    Fixture fixture = fixture(LENIENT);
    fixture.build("compileJava");

    Files.delete(dir.resolve(APP));
    fixture.build("compileJava");

    assertThat(findings(fixture)).isEmpty();
  }

  @Test
  void aFixedCompileErrorLeavesWhatAFullCompileReports() {
    Fixture fixture = fixture(LENIENT);
    fixture.build("compileJava");
    String broken = THREE_FINDINGS.replace("Old.gone();", "Old.gone();\n    int x = missing;");
    fixture.file(APP, broken);
    fixture.buildAndFail("compileJava");
    assertThat(findings(fixture)).contains("javac null error " + APP + ":20 :compileJava");

    fixture.file(APP, THREE_FINDINGS.replace("new IllegalStateException(\"x\");", ""));
    fixture.build("compileJava");
    String incremental = fixture.read(FILE);
    fixture.build("compileJava", "--rerun");

    assertThat(incremental).isEqualTo(fixture.read(FILE));
    assertThat(findings(fixture)).hasSize(2);
  }

  @Test
  void revertingAFailedChangeBringsBackTheFindingsFromBeforeIt() {
    Fixture fixture = withBuildCache(fixture(LENIENT), dir.resolve("cache"));
    fixture.build("compileJava", "--build-cache");
    String before = fixture.read(FILE);
    String broken = THREE_FINDINGS.replace("Old.gone();", "Old.gone();\n    int x = missing;");

    fixture.file(APP, broken);
    fixture.buildAndFail("compileJava");
    fixture.file(APP, THREE_FINDINGS);
    fixture.build("compileJava");
    assertThat(fixture.read(FILE)).isEqualTo(before);

    fixture.file(APP, broken);
    fixture.buildAndFail("compileJava", "--build-cache");
    fixture.file(APP, THREE_FINDINGS);
    BuildResult restored = fixture.build("compileJava", "--build-cache");

    assertThat(outcome(restored, COMPILE)).isEqualTo(TaskOutcome.FROM_CACHE);
    assertThat(fixture.read(FILE)).isEqualTo(before);
  }

  @Test
  void anUpToDateOrCachedCompileKeepsItsFindingsInAnotherCheckout(@TempDir Path other) {
    Path cache = dir.resolve("cache");
    Fixture fixture = withBuildCache(fixture(LENIENT), cache);
    fixture.build("compileJava", "--build-cache");
    String first = fixture.read(FILE);

    BuildResult upToDate = fixture.build("compileJava", "--build-cache");
    assertThat(outcome(upToDate, COMPILE)).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(fixture.read(FILE)).isEqualTo(first);

    Fixture copy = withBuildCache(fixture(other, LENIENT), cache);
    BuildResult cached = copy.build("compileJava", "--build-cache");

    assertThat(outcome(cached, COMPILE)).isEqualTo(TaskOutcome.FROM_CACHE);
    assertThat(copy.read(FILE)).isEqualTo(first);
  }

  @Test
  void eachModuleInAParallelBuildKeepsOnlyItsOwnFindings() {
    Fixture fixture = modules();

    fixture.build("compileJava", "--parallel");

    for (String module : List.of("m1", "m2", "m3")) {
      assertThat(findings(fixture.read(module + "/" + FILE)))
          .describedAs(module)
          .hasSize(3)
          .allMatch(finding -> finding.endsWith(" :" + module + ":compileJava"))
          .allMatch(finding -> finding.contains(" " + APP + ":"));
    }
  }

  @Test
  void theConfigurationCacheIsReused() {
    Fixture fixture = fixture(LENIENT);
    fixture.build("compileJava");

    BuildResult second = fixture.build("compileJava");

    assertThat(second.getOutput()).contains("Configuration cache entry reused.");
    assertThat(findings(fixture)).hasSize(3);
  }

  @Test
  void aForkedCompilerWritesTheSameFile() {
    Fixture fixture = fixture(LENIENT);
    fixture.build("compileJava");
    String inProcess = fixture.read(FILE);

    fixture.file(
        "build.gradle.kts",
        script(
            LENIENT + "tasks.withType<JavaCompile>().configureEach { options.isFork = true }\n"));
    fixture.build("compileJava");

    assertThat(fixture.read(FILE)).isEqualTo(inProcess);
  }

  @Test
  void findingsInEverySourceSetAreListedWithTheirTask() {
    String test = "package app;\n\nclass AppTest {\n  void old() {\n    Old.gone();\n  }\n}\n";
    Fixture fixture =
        fixture(
                LENIENT
                    + """
                    testing {
                        suites {
                            register<JvmTestSuite>("integrationTest") {
                                dependencies { implementation(project()) }
                            }
                        }
                    }
                    """)
            .file("src/test/java/app/AppTest.java", test)
            .file("src/integrationTest/java/app/AppTest.java", test);

    fixture.build("compileJava", "compileTestJava", "compileIntegrationTestJava");

    assertThat(findings(fixture))
        .contains(
            "javac removal warning src/test/java/app/AppTest.java:5 :compileTestJava",
            "javac removal warning src/integrationTest/java/app/AppTest.java:5"
                + " :compileIntegrationTestJava")
        .hasSize(5);
  }

  @Test
  void javacsOwnFindingsAreListedWithErrorProneOff() {
    Fixture fixture =
        fixture("sterling { errorProne { enabled = false } }\n")
            .file("src/main/java/app/package-info.java", "package app;\n")
            .file(
                APP,
                "package app;\n\npublic class App {\n  void old() {\n    Old.gone();\n  }\n\n"
                    + "  void dead() {\n    new IllegalStateException(\"x\");\n  }\n}\n");

    fixture.build("compileJava");

    assertThat(findings(fixture))
        .containsExactly("javac removal warning " + APP + ":5 :compileJava");
  }

  @Test
  void stlFixLeavesWhatTheNextCompileReportsUnchanged() {
    Fixture fixture =
        fixture(LENIENT)
            .file(
                "src/main/java/app/Named.java",
                "package app;\n\npublic class Named {\n  public String toString() {\n"
                    + "    return \"n\";\n  }\n}\n");
    fixture.build("compileJava");

    fixture.build("stlFix");
    fixture.build("stlLint");
    String afterFix = fixture.read(FILE);
    fixture.build("compileJava", "--rerun");

    assertThat(afterFix).isEqualTo(fixture.read(FILE));
    assertThat(findings(fixture)).noneMatch(finding -> finding.contains("MissingOverride"));
  }

  @Test
  void requireExplicitNullMarkingFindingsGoOnceThePackageIsMarked() throws IOException {
    Fixture fixture =
        fixture(LENIENT + "sterling { nullAway { requireExplicitNullMarking = true } }\n");
    Files.delete(dir.resolve("src/main/java/app/package-info.java"));
    fixture.build("compileJava");
    assertThat(findings(fixture))
        .contains(
            "NullAway RequireExplicitNullMarking warning src/main/java/app/Clean.java:3"
                + " :compileJava");

    fixture.file("src/main/java/app/package-info.java", NULL_MARKED);
    fixture.build("compileJava");

    assertThat(findings(fixture)).noneMatch(finding -> finding.contains("RequireExplicit"));
  }

  @Test
  void aSourceWithNoClassLosesItsFindingOnceFixed() {
    String unusedImport = "package app;\n\nimport java.util.List;\n";
    Fixture fixture =
        fixture(LENIENT + "sterling { errorProne { warn(\"RemoveUnusedImports\") } }\n")
            .file("src/main/java/app/package-info.java", unusedImport);
    fixture.build("compileJava");
    assertThat(findings(fixture))
        .contains(
            "ErrorProne RemoveUnusedImports warning src/main/java/app/package-info.java:3"
                + " :compileJava");

    fixture.file("src/main/java/app/package-info.java", "package app;\n");
    fixture.build("compileJava");

    assertThat(findings(fixture)).noneMatch(finding -> finding.contains("package-info"));
  }

  @Test
  void aSourceWithNoClassKeepsItsFindingUntilTheArgumentsChange() throws IOException {
    String settings = LENIENT + "sterling { errorProne { warn(\"RemoveUnusedImports\") } }\n";
    Fixture fixture =
        fixture(settings)
            .file(
                "src/main/java/app/package-info.java", "package app;\n\nimport java.util.List;\n");
    Files.delete(dir.resolve(APP));
    Files.delete(dir.resolve("src/main/java/app/Clean.java"));
    fixture.build("compileJava");
    String unused =
        "ErrorProne RemoveUnusedImports warning src/main/java/app/package-info.java:3 :compileJava";
    assertThat(findings(fixture)).containsExactly(unused);

    // The only class is rewritten; package-info.java isn't recompiled.
    fixture.file("src/main/java/app/Old.java", OLD + "// edited\n");
    fixture.build("compileJava");
    assertThat(findings(fixture)).containsExactly(unused);

    fixture.file(
        "build.gradle.kts",
        script(LENIENT + "sterling { errorProne { disable(\"RemoveUnusedImports\") } }\n"));
    fixture.build("compileJava");
    assertThat(findings(fixture)).isEmpty();
  }

  @Test
  void aClassNamedUnlikeItsFileKeepsAndLosesItsFindings() {
    String helpers =
        "package app;\n\nclass HelperA {\n  void dead() {\n    new IllegalStateException(\"x\");"
            + "\n  }\n}\n";
    Fixture fixture = fixture(LENIENT).file("src/main/java/app/Helpers.java", helpers);
    fixture.build("compileJava");
    String found = "ErrorProne DeadException warning src/main/java/app/Helpers.java:5 :compileJava";
    assertThat(findings(fixture)).contains(found);

    fixture.file("src/main/java/app/Clean.java", CLEAN + "// edited\n");
    fixture.build("compileJava");
    assertThat(findings(fixture)).contains(found);

    fixture.file("src/main/java/app/Helpers.java", "package app;\n\nclass HelperA {}\n");
    fixture.build("compileJava");
    assertThat(findings(fixture)).noneMatch(finding -> finding.contains("Helpers.java"));
  }

  @Test
  void aDefaultPackageClassDoesNotStandForOneInAPackage() {
    Fixture fixture = fixture(LENIENT).file("src/main/java/App.java", "public class App {}\n");
    fixture.build("compileJava");
    List<String> before = findings(fixture);

    fixture.file("src/main/java/App.java", "public class App {}\n// edited\n");
    fixture.build("compileJava");

    assertThat(before).hasSize(4);
    assertThat(findings(fixture)).isEqualTo(before);
  }

  @Test
  void aCompileErrorInGeneratedCodeIsListedButItsWarningsAreNot() {
    Fixture fixture =
        fixture(LENIENT + "sourceSets.main { java.srcDir(\"build/generated/gen\") }\n")
            .file(
                "build/generated/gen/gen/Gen.java",
                "package gen;\n\npublic class Gen {\n  void old() {\n    app.Old.gone();\n  }\n}\n");
    fixture.build("compileJava");
    assertThat(findings(fixture)).noneMatch(finding -> finding.contains("Gen.java"));

    fixture.file(
        "build/generated/gen/gen/Gen.java",
        "package gen;\n\npublic class Gen {\n  int x = missing;\n}\n");
    fixture.buildAndFail("compileJava");

    assertThat(findings(fixture))
        .contains("javac null error build/generated/gen/gen/Gen.java:4 :compileJava");
  }

  @Test
  void stlLintWithErrorProneTurnedOffDropsItsFindings() {
    Fixture fixture = fixture(LENIENT);
    fixture.build("compileJava");
    assertThat(findings(fixture)).hasSize(3);

    fixture.file(
        "build.gradle.kts", script(LENIENT + "sterling { errorProne { enabled = false } }\n"));
    BuildResult result = fixture.build("stlLint");

    assertThat(outcome(result, COMPILE)).isNull();
    assertThat(outcome(result, ":stlFindings")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(findings(fixture))
        .containsExactly("javac removal warning " + APP + ":19 :compileJava");
  }

  @Test
  void aCleanProjectWritesAnEmptyList() throws IOException {
    Fixture fixture = fixture("");
    Files.delete(dir.resolve(APP));

    fixture.build("compileJava");

    assertThat(fixture.read(FILE)).endsWith(",\"findings\":[]}\n");
  }

  @Test
  void moreThanAHundredErrorsAreAllListed() {
    StringBuilder source =
        new StringBuilder("package app;\n\npublic class App {\n  void dead() {\n");
    for (int i = 0; i < 150; i++) {
      source.append("    new IllegalStateException(\"").append(i).append("\");\n");
    }
    source.append("  }\n}\n");
    Fixture fixture = fixture("").file(APP, source.toString());

    BuildResult result = fixture.buildAndFail("compileJava");

    assertThat(findings(fixture))
        .hasSize(150)
        .allMatch(finding -> finding.contains("DeadException error"));
    assertThat(
            Pattern.compile("App.java:\\d+: error: \\[DeadException]")
                .matcher(result.getOutput())
                .results()
                .count())
        .isGreaterThanOrEqualTo(150);
  }

  @Test
  void aDiagnosticJavacPrintsTwiceIsWrittenOnce() {
    Fixture fixture =
        fixture(LENIENT)
            .file(
                "src/main/java/app/Gone.java",
                "package app;\n\n@Deprecated(forRemoval = true)\npublic class Gone {}\n")
            .file(
                "src/main/java/app/Twice.java",
                "package app;\n\npublic class Twice {\n  Gone gone = new Gone();\n}\n");

    BuildResult result = fixture.build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(
            Pattern.compile("Twice.java:4: warning: \\[removal]")
                .matcher(result.getOutput())
                .results()
                .count())
        .isGreaterThanOrEqualTo(2);
    assertThat(findings(fixture).stream().filter(finding -> finding.contains("Twice.java")))
        .containsExactly("javac removal warning src/main/java/app/Twice.java:4 :compileJava");
  }

  @Test
  void anUpToDateBuildWritesTheSameFileWithNothingStale() {
    Fixture fixture = fixture(LENIENT);
    fixture.build("compileJava");
    String first = fixture.read(FILE);

    BuildResult again = fixture.build("compileJava");

    assertThat(outcome(again, COMPILE)).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(fixture.read(FILE)).isEqualTo(first);
    assertThat(findings(fixture)).hasSize(3).noneMatch(finding -> finding.endsWith(" stale"));
  }

  @Test
  void aProfileChangeWithErrorProneOffLeavesAnUpToDateCompilesFindingsFresh() {
    String off = "sterling { errorProne { enabled = false } }\n";
    // Without Error Prone there's no JSpecify on the classpath, so only the [removal] is left.
    Fixture fixture =
        fixture(LENIENT + off)
            .file("src/main/java/app/package-info.java", "package app;\n")
            .file(
                APP,
                "package app;\n\npublic class App {\n  void old() {\n    Old.gone();\n  }\n}\n");
    fixture.build("compileJava");

    // errorsAsWarnings goes from true to false, which does nothing while Error Prone is off.
    fixture.file("build.gradle.kts", script(off));
    BuildResult result = fixture.build("compileJava");

    assertThat(outcome(result, COMPILE)).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(fixture.read(FILE)).contains("\"profile\":\"STANDARD\"");
    assertThat(findings(fixture))
        .containsExactly("javac removal warning " + APP + ":5 :compileJava");
  }

  @Test
  void aModuleSkippedByAnotherModulesFailureMarksItsFindingsStale() {
    Fixture fixture = modules();
    fixture.file(
        "m2/build.gradle.kts",
        script(LENIENT + "dependencies { implementation(project(\":m1\")) }\n"));
    fixture.build("compileJava");
    assertThat(findings(fixture.read("m2/" + FILE))).hasSize(3);

    // STANDARD: m1's NullAway and Error Prone errors fail it, so m2's compile never runs.
    fixture.file("m1/build.gradle.kts", script(""));
    fixture.file(
        "m2/build.gradle.kts", script("dependencies { implementation(project(\":m1\")) }\n"));
    BuildResult result = fixture.buildAndFail(":m2:compileJava", "--continue");

    assertThat(outcome(result, ":m1:compileJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, ":m2:compileJava")).isNull();
    assertThat(outcome(result, ":m2:stlFindings")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("m2/" + FILE)).contains("\"profile\":\"STANDARD\"");
    // errorsAsWarnings changed, which leaves javac's own warning as it was.
    assertThat(findings(fixture.read("m2/" + FILE)))
        .hasSize(3)
        .allMatch(finding -> finding.contains(" warning "))
        .allMatch(finding -> finding.startsWith("javac ") != finding.endsWith(" stale"));
    assertThat(findings(fixture.read("m1/" + FILE)))
        .contains("NullAway NullAway error " + APP + ":11 :m1:compileJava");

    // Both modules fixed: m2 compiles again, so nothing is stale, and stays so while up to date.
    for (String module : List.of("m1", "m2")) {
      fixture.file(module + "/" + APP, ONLY_REMOVAL);
    }
    BuildResult fixed = fixture.build(":m2:compileJava");

    assertThat(outcome(fixed, ":m2:compileJava")).isEqualTo(TaskOutcome.SUCCESS);
    String fresh = fixture.read("m2/" + FILE);
    assertThat(findings(fresh))
        .containsExactly("javac removal warning " + APP + ":5 :m2:compileJava");

    BuildResult again = fixture.build(":m2:compileJava");

    assertThat(outcome(again, ":m1:compileJava")).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(outcome(again, ":m2:compileJava")).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(fixture.read("m2/" + FILE)).isEqualTo(fresh);
  }

  @Test
  void aModuleWhoseCompileNeverRanSaysSoRatherThanLookingClean() {
    Fixture fixture = modules();
    fixture.file("m1/build.gradle.kts", script(""));
    fixture.file(
        "m2/build.gradle.kts", script("dependencies { implementation(project(\":m1\")) }\n"));

    // m1's errors fail it in the first build, so m2's compile has never run.
    BuildResult result = fixture.buildAndFail(":m2:compileJava", "--continue");

    assertThat(outcome(result, ":m2:compileJava")).isNull();
    assertThat(fixture.read("m2/" + FILE))
        .contains("\"notCompiled\":[\":m2:compileJava\"],\"findings\":[]");
    assertThat(fixture.read("m1/" + FILE)).contains("\"notCompiled\":[]");

    for (String module : List.of("m1", "m2")) {
      fixture.file(module + "/" + APP, ONLY_REMOVAL);
    }
    fixture.build(":m2:compileJava");

    assertThat(fixture.read("m2/" + FILE)).contains("\"notCompiled\":[]");
    assertThat(findings(fixture.read("m2/" + FILE)))
        .containsExactly("javac removal warning " + APP + ":5 :m2:compileJava");
  }

  @Test
  void aCompileOnlyStlFixRanStillCountsAsNotCompiled() {
    Fixture fixture = fixture(LENIENT);

    fixture.build("stlFix");

    // stlFix's compile patches and records nothing, so the findings aren't known yet.
    assertThat(fixture.read(FILE)).contains("\"notCompiled\":[\":compileJava\"]");

    fixture.build("compileJava");

    assertThat(fixture.read(FILE)).contains("\"notCompiled\":[]");
  }

  private Fixture modules() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "settings.gradle.kts",
                "rootProject.name = \"consumer\"\ninclude(\"m1\", \"m2\", \"m3\")\n");
    for (String module : List.of("m1", "m2", "m3")) {
      fixture
          .file(module + "/build.gradle.kts", script(LENIENT))
          .file(module + "/src/main/java/app/package-info.java", NULL_MARKED)
          .file(module + "/" + APP, THREE_FINDINGS)
          .file(module + "/src/main/java/app/Old.java", OLD);
    }
    return fixture;
  }

  private static Fixture withBuildCache(Fixture fixture, Path cache) {
    return fixture.file(
        "settings.gradle.kts",
        """
        rootProject.name = "consumer"
        buildCache { local { directory = file("%s") } }
        """
            .formatted(cache.toAbsolutePath().toString().replace('\\', '/')));
  }
}
