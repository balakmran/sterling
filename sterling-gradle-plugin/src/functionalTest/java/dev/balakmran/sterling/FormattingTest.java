package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Spotless with google-java-format, run by stlFmt and stlFmtCheck behind the format flag. */
class FormattingTest {
  private static final String UNFORMATTED =
      """
      import java.util.List;
      public class App {   void f( ) { } ; }
      """;

  private static final String FORMATTED =
      """
      public class App {
        void f() {}
      }
      """;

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
                + script);
  }

  private static boolean ranSpotless(BuildResult result) {
    return result.getTasks().stream()
        .map(BuildTask::getPath)
        .anyMatch(p -> p.startsWith(":spotless"));
  }

  @Test
  void anUnformattedFileFailsStlFmtCheck() {
    BuildResult result =
        fixture("").file("src/main/java/App.java", UNFORMATTED).buildAndFail("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);
    assertThat(outcome(result, ":stlFmtCheck")).isNull();
    assertThat(result.getOutput())
        .contains(" stlFmt' to fix all violations.")
        .doesNotContain("spotlessApply");
  }

  @Test
  void aProjectsOwnFixMessageWins() {
    BuildResult result =
        fixture(
                """
                tasks.withType<com.diffplug.gradle.spotless.SpotlessCheck>().configureEach {
                    runToFixMessage = "Run the formatter."
                }
                """)
            .file("src/main/java/App.java", UNFORMATTED)
            .buildAndFail("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("Run the formatter.").doesNotContain("stlFmt'");
  }

  @Test
  void withFormatOffTheProjectsOwnGoogleJavaFormatRunsAndNamesSpotlessApply() {
    BuildResult result =
        fixture(
                """
                spotless { java { googleJavaFormat() } }
                sterling { format { enabled = false } }
                """)
            .file("src/main/java/App.java", UNFORMATTED)
            .buildAndFail("spotlessCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput())
        .contains(" spotlessApply' to fix all violations.")
        .doesNotContain("stlFmt'");
  }

  @Test
  void withFormatOffAFormatterAndTargetSetBeforeSterlingAreKept() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                """
                import dev.balakmran.sterling.SterlingExtension

                plugins {
                    java
                    id("com.diffplug.spotless")
                    id("dev.balakmran.sterling") apply false
                }

                repositories { mavenCentral() }
                spotless { java { target("src/main/java/**/*.java"); eclipse() } }
                apply(plugin = "dev.balakmran.sterling")
                configure<SterlingExtension> { format { enabled = false } }
                """)
            .file("src/main/java/App.java", UNFORMATTED)
            .file("src/test/java/App.java", UNFORMATTED);

    fixture.build("spotlessApply");

    // Eclipse's own layout indents with tabs.
    assertThat(fixture.read("src/main/java/App.java")).contains("\n\tvoid f() {");
    assertThat(fixture.read("src/test/java/App.java")).isEqualTo(UNFORMATTED);
  }

  @Test
  void withFormatOffTheProjectsFormatterCanJoinTheGate() {
    BuildResult result =
        fixture(
                """
                sterling { format { enabled = false } }
                spotless { java { palantirJavaFormat() } }
                tasks.named("stlFmtCheck") { dependsOn("spotlessCheck") }
                """)
            .file("src/main/java/App.java", FORMATTED)
            .buildAndFail("stlCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).doesNotContain("Warning:");
  }

  @Test
  void withFormatOffAndNoFormatterSpotlessChangesNoJava() {
    Fixture fixture =
        fixture("sterling { format { enabled = false } }")
            .file("src/main/java/App.java", UNFORMATTED);

    fixture.build("spotlessApply", "spotlessCheck");

    assertThat(fixture.read("src/main/java/App.java")).isEqualTo(UNFORMATTED);
  }

  @Test
  void stlFmtReformatsDropsRedundantSemicolonsAndUnusedImportsThenTheCheckPasses() {
    Fixture fixture = fixture("").file("src/main/java/App.java", UNFORMATTED);

    BuildResult apply = fixture.build("stlFmt");
    assertThat(outcome(apply, ":spotlessJavaApply")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("src/main/java/App.java")).isEqualTo(FORMATTED);

    BuildResult check = fixture.build("stlFmtCheck");
    assertThat(outcome(check, ":spotlessJavaCheck"))
        .isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE);
    assertThat(outcome(check, ":stlFmtCheck")).isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE);
  }

  @Test
  void formatDisabledStlFmtAndStlFmtCheckDontRunSpotless() {
    Fixture fixture =
        fixture("sterling { format { enabled = false } }")
            .file("src/main/java/App.java", UNFORMATTED);

    BuildResult result = fixture.build("stlFmt", "stlFmtCheck");

    assertThat(outcome(result, ":stlFmtCheck")).isEqualTo(TaskOutcome.UP_TO_DATE);
    assertThat(ranSpotless(result)).isFalse();
    assertThat(fixture.read("src/main/java/App.java")).isEqualTo(UNFORMATTED);
  }

  @Test
  void spotlessDoesntAttachToCheckItself() {
    // With the gate detached, anything Spotless ran under check would be its own doing.
    BuildResult result =
        fixture("sterling { attachToCheck = false }")
            .file("src/main/java/App.java", UNFORMATTED)
            .build("check");

    assertThat(ranSpotless(result)).isFalse();
  }

  @Test
  void generatedSourcesUnderBuildGeneratedAreNotFormatChecked() {
    BuildResult result =
        fixture("sourceSets.main { java.srcDir(\"build/generated/sources/openapi\") }\n")
            .file("src/main/java/App.java", FORMATTED)
            .file("build/generated/sources/openapi/Gen.java", "public class Gen {   }\n")
            .build("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.SUCCESS);
  }

  // As protobuf's generateProto does: the source set's directory is the task's output.
  private static final String GENERATOR =
      """
      val generate = tasks.register("generate") {
          val out = layout.buildDirectory.dir("generate-proto")
          outputs.dir(out)
          doLast { out.get().file("Gen.java").asFile.writeText("public class Gen {   }") }
      }
      sourceSets.main { java.srcDir(generate) }
      """;

  @Test
  void aGeneratorThatWritesIntoASourceSetDoesNotRunToCheckFormatting() {
    BuildResult result =
        fixture(GENERATOR).file("src/main/java/App.java", UNFORMATTED).buildAndFail("stlFmtCheck");

    assertThat(outcome(result, ":generate")).isNull();
    assertThat(outcome(result, ":compileJava")).isNull();
    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("App.java").doesNotContain("Gen.java");
  }

  @Test
  void formattingAndAGeneratorInOneBuildNeedNoDependencyBetweenThem() {
    // Gradle fails a task that reads another's output without depending on it.
    BuildResult result =
        fixture(GENERATOR)
            .file("src/main/java/App.java", FORMATTED)
            .build("stlFmtCheck", "stlFmt", "compileJava");

    assertThat(outcome(result, ":generate")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":spotlessJava")).isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE);
  }

  private static final String STACKED_FIELD =
      """
      import jakarta.validation.constraints.NotBlank;
      import jakarta.validation.constraints.Size;

      public class App {
        private static final int MAX_PAYLOAD_SIZE = 10;

        @NotBlank(message = "uadInput is required and must not be blank")
        @Size(max = MAX_PAYLOAD_SIZE, message = "uadInput exceeds maximum allowed size (10 MB)")
        @Deprecated
        private String uadInput = "";
      }
      """;

  // The layout 0.2.0's formatAnnotations() step gave STACKED_FIELD: two joined past column 100.
  private static final String JOINED_FIELD = STACKED_FIELD.replace("\n  @Size(", " @Size(");

  private static final String VALIDATION =
      "dependencies { compileOnly(\"jakarta.validation:jakarta.validation-api:3.1.1\") }\n";

  private static final String FORMAT_ANNOTATIONS =
      "sterling { format { formatAnnotations = true } }\n";

  @Test
  void stackedAnnotationsOnePerLineAreFormattedAndNoLineExceedsTheLimit() {
    Fixture fixture = fixture(VALIDATION).file("src/main/java/App.java", STACKED_FIELD);

    BuildResult result = fixture.build("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("src/main/java/App.java").lines()).allMatch(l -> l.length() <= 100);
  }

  @Test
  void annotationsJoinedOntoOneLineFailTheCheckAndStlFmtSplitsThem() {
    Fixture fixture = fixture(VALIDATION).file("src/main/java/App.java", JOINED_FIELD);

    BuildResult check = fixture.buildAndFail("stlFmtCheck");
    assertThat(outcome(check, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);

    BuildResult apply = fixture.build("stlFmt");
    assertThat(outcome(apply, ":spotlessJavaApply")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("src/main/java/App.java")).isEqualTo(STACKED_FIELD);
    assertThat(fixture.read("src/main/java/App.java").lines()).allMatch(l -> l.length() <= 100);

    BuildResult passing = fixture.build("stlFmtCheck");
    assertThat(outcome(passing, ":spotlessJavaCheck"))
        .isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE);
  }

  @Test
  void formatAnnotationsOnKeepsTheJoinedLayout() {
    Fixture fixture =
        fixture(VALIDATION + FORMAT_ANNOTATIONS).file("src/main/java/App.java", JOINED_FIELD);

    BuildResult result = fixture.build("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.SUCCESS);
  }

  private static final String FOUR_SPACE =
      """
      public class App {
          void f() {}
      }
      """;

  private static final String AOSP =
      "sterling { format { style = dev.balakmran.sterling.FormatSettings.Style.AOSP } }\n";

  // App.java with a comment only ISO-8859-1 can decode, as its bytes.
  private static byte[] latin1(String source) {
    return ("// Gr\u00fc\u00dfe\n" + source).getBytes(ISO_8859_1);
  }

  @Test
  void sourcesAreFormattedInTheEncodingTheCompileReadsThemIn() throws IOException {
    Fixture fixture =
        fixture("tasks.withType<JavaCompile>().configureEach { options.encoding = \"ISO-8859-1\" }")
            .file("src/main/java/App.java", "");
    Path app = dir.resolve("src/main/java/App.java");
    Files.write(app, latin1("public class App {   void f( ) { } }\n"));

    BuildResult check = fixture.buildAndFail("stlFmtCheck");
    assertThat(check.getOutput())
        .contains(" stlFmt' to fix all violations.")
        .doesNotContain("Encoding error");

    fixture.build("stlFmt");
    assertThat(Files.readAllBytes(app)).isEqualTo(latin1(FORMATTED));
    fixture.build("stlFmtCheck");
  }

  @Test
  void spotlesssOwnEncodingWinsOverTheCompiles() throws IOException {
    assertFormattedAsLatin1("spotless { encoding(\"ISO-8859-1\") }\n");
  }

  @Test
  void theJavaFormatsOwnEncodingWinsOverTheCompiles() throws IOException {
    assertFormattedAsLatin1("spotless { java { setEncoding(\"ISO-8859-1\") } }\n");
  }

  // Spotless rejects the file in the compile's encoding here, so passing means its own was used.
  private void assertFormattedAsLatin1(String ownEncoding) throws IOException {
    Fixture fixture =
        fixture(
                "tasks.withType<JavaCompile>().configureEach { options.encoding = \"US-ASCII\" }\n"
                    + ownEncoding)
            .file("src/main/java/App.java", "");
    Files.write(dir.resolve("src/main/java/App.java"), latin1(FORMATTED));

    BuildResult result = fixture.build("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void anEncodingJavaDoesntKnowIsLeftForJavacToReport() {
    for (String unknown : List.of("no-such-charset", "not a charset name")) {
      Fixture fixture =
          fixture(
                  "tasks.withType<JavaCompile>().configureEach { options.encoding = \""
                      + unknown
                      + "\" }\n")
              .file("src/main/java/App.java", FORMATTED);

      assertThat(outcome(fixture.build("stlFmtCheck"), ":stlFmtCheck"))
          .as(unknown)
          .isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE);
    }
  }

  @Test
  void aSecondJavaFormatterInTheBuildScriptIsWarnedAbout() {
    Fixture fixture =
        fixture("spotless { java { palantirJavaFormat() } }\n")
            .file("settings.gradle.kts", "rootProject.name = \"demo\"\n")
            .file("src/main/java/App.java", UNFORMATTED);

    BuildResult result = fixture.build("stlFmt");

    assertThat(result.getOutput())
        .containsOnlyOnce(
            "Warning: Spotless runs palantirJavaFormat() after Sterling's google-java-format in root"
                + " project 'demo', so stlFmt and stlFmtCheck follow palantirJavaFormat().");
    // As the warning says, the project's formatter, which indents by 4, decides.
    assertThat(fixture.read("src/main/java/App.java")).contains("\n    void f() {}");
    assertThat(fixture.build("help").getOutput()).doesNotContain("palantirJavaFormat()");
  }

  @Test
  void aSecondJavaFormatterAddedBeforeSterlingIsWarnedAbout() {
    Fixture fixture =
        new Fixture(dir)
            .file(
                "build.gradle.kts",
                """
                plugins {
                    java
                    id("com.diffplug.spotless")
                    id("dev.balakmran.sterling") apply false
                }

                repositories { mavenCentral() }
                spotless { java { eclipse() } }
                apply(plugin = "dev.balakmran.sterling")
                """)
            .file("settings.gradle.kts", "rootProject.name = \"demo\"\n")
            .file("src/main/java/App.java", UNFORMATTED);

    BuildResult result = fixture.build("stlFmt");

    assertThat(result.getOutput())
        .containsOnlyOnce(
            "Warning: Spotless runs eclipse() before Sterling's google-java-format in root project"
                + " 'demo', which overwrites it.");
    assertThat(fixture.read("src/main/java/App.java")).isEqualTo(FORMATTED);
  }

  @Test
  void aFormatterThatReplacesSterlingsIsNotWarnedAbout() {
    BuildResult result =
        fixture("spotless { java { clearSteps(); palantirJavaFormat() } }\n")
            .file("src/main/java/App.java", UNFORMATTED)
            .build("stlFmt");

    assertThat(result.getOutput()).doesNotContain("Warning:");
  }

  @Test
  void aSecondJavaFormatterIsNoConcernWithFormatOff() {
    BuildResult result =
        fixture(
                """
                spotless { java { palantirJavaFormat() } }
                sterling { format { enabled = false } }
                """)
            .file("src/main/java/App.java", UNFORMATTED)
            .build("spotlessApply");

    assertThat(result.getOutput()).doesNotContain("Warning:");
  }

  @Test
  void aospStyleAcceptsFourSpaceSources() {
    BuildResult result =
        fixture(AOSP).file("src/main/java/App.java", FOUR_SPACE).build("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void aospStyleRejectsTwoSpaceSourcesAndStlFmtReindentsThem() {
    Fixture fixture = fixture(AOSP).file("src/main/java/App.java", FORMATTED);

    BuildResult check = fixture.buildAndFail("stlFmtCheck");
    assertThat(outcome(check, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);

    BuildResult apply = fixture.build("stlFmt");
    assertThat(outcome(apply, ":spotlessJavaApply")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("src/main/java/App.java")).isEqualTo(FOUR_SPACE);
  }

  @Test
  void styleIsHonouredWhenSpotlessJavaIsRealisedBeforeTheSterlingBlock() {
    BuildResult result =
        fixture("tasks.named(\"spotlessJava\").get()\n\n" + AOSP)
            .file("src/main/java/App.java", FOUR_SPACE)
            .build("stlFmtCheck");

    assertThat(outcome(result, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void settingStyleAfterSpotlessReadItFailsInsteadOfBeingIgnored() {
    BuildResult result =
        // Realised early, spotlessJava reads the style in Spotless's afterEvaluate, before this
        // one.
        fixture("tasks.named(\"spotlessJava\").get()\nafterEvaluate { " + AOSP.strip() + " }\n")
            .file("src/main/java/App.java", FOUR_SPACE)
            .buildAndFail("stlFmtCheck");

    assertThat(result.getOutput()).contains("style").contains("is final");
    assertThat(outcome(result, ":spotlessJavaCheck")).isNull();
  }

  @Test
  void turningFormattingOffAfterSpotlessReadItFailsInsteadOfBeingIgnored() {
    BuildResult result =
        fixture(
                """
                tasks.named("spotlessJava").get()
                afterEvaluate { sterling { format { enabled = false } } }
                """)
            .file("src/main/java/App.java", FORMATTED)
            .buildAndFail("stlFmtCheck");

    assertThat(result.getOutput()).contains("enabled").contains("is final");
    assertThat(outcome(result, ":spotlessJavaCheck")).isNull();
  }

  private static final String RATCHET = "sterling { format { ratchetFrom = \"main\" } }\n";

  // Runs git in the fixture, with an identity and no signing so the user's config doesn't matter.
  private void git(String... args) {
    List<String> command =
        new ArrayList<>(
            List.of(
                "git",
                "-c",
                "user.name=Sterling Test",
                "-c",
                "user.email=test@example.com",
                "-c",
                "commit.gpgsign=false"));
    command.addAll(List.of(args));
    try {
      Process process =
          new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
      String output = new String(process.getInputStream().readAllBytes(), UTF_8);
      if (process.waitFor() != 0) {
        throw new IllegalStateException(String.join(" ", command) + " failed:\n" + output);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  // A repository on main with an unformatted Old.java committed and a formatted New.java.
  private Fixture ratchetFixture(String script) {
    Fixture fixture =
        fixture(script)
            .file(".gitignore", ".gradle/\nbuild/\n")
            .file("src/main/java/Old.java", UNFORMATTED.replace("App", "Old"))
            .file("src/main/java/New.java", FORMATTED.replace("App", "New"));
    git("init", "-q", "-b", "main");
    git("add", ".");
    git("commit", "-q", "-m", "initial");
    return fixture;
  }

  @Test
  void ratchetChecksAndFormatsOnlyFilesChangedSinceTheReference() {
    String newUnformatted = UNFORMATTED.replace("App", "New");
    Fixture fixture = ratchetFixture(RATCHET).file("src/main/java/New.java", newUnformatted);

    BuildResult check = fixture.buildAndFail("stlFmtCheck");
    assertThat(outcome(check, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);
    assertThat(check.getOutput()).contains("New.java").doesNotContain("Old.java");

    BuildResult apply = fixture.build("stlFmt");
    assertThat(outcome(apply, ":spotlessJavaApply")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("src/main/java/New.java")).isEqualTo(FORMATTED.replace("App", "New"));
    assertThat(fixture.read("src/main/java/Old.java")).isEqualTo(UNFORMATTED.replace("App", "Old"));

    BuildResult passing = fixture.build("stlFmtCheck");
    assertThat(outcome(passing, ":spotlessJavaCheck"))
        .isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE);
  }

  @Test
  void ratchetReusesTheConfigurationCacheAndHonoursAMovedReference() {
    Fixture fixture = ratchetFixture(RATCHET);
    git("checkout", "-q", "-b", "feature");
    fixture.file("src/main/java/Old.java", UNFORMATTED.replace("App", "Older"));
    git("commit", "-q", "-am", "change Old.java");

    // On a new machine, JGit's first run writes ~/.config/jgit/config, a configuration cache input.
    fixture.buildAndFail("stlFmtCheck");

    BuildResult first = fixture.buildAndFail("stlFmtCheck");
    assertThat(outcome(first, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);

    BuildResult second = fixture.buildAndFail("stlFmtCheck");
    assertThat(second.getOutput()).contains("Reusing configuration cache.");
    assertThat(outcome(second, ":spotlessJavaCheck")).isEqualTo(TaskOutcome.FAILED);

    // main now includes the change, so nothing differs from it. Whether Gradle reuses the cache
    // entry or not, the moved ref must be honoured.
    git("branch", "-f", "main", "feature");
    BuildResult third = fixture.build("stlFmtCheck");
    assertThat(outcome(third, ":spotlessJavaCheck"))
        .isIn(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE);
  }

  @Test
  void stlInfoJsonReportsTheStyleAndRatchet() {
    String json =
        fixture(
                "sterling { format { style = dev.balakmran.sterling.FormatSettings.Style.AOSP;"
                    + " ratchetFrom = \"origin/main\" } }\n")
            .build("-q", "stlInfo", "--json")
            .getOutput();

    assertThat(json)
        .contains(
            "\"format\":{\"enabled\":true,\"style\":\"AOSP\",\"formatAnnotations\":false,"
                + "\"ratchetFrom\":\"origin/main\",");
  }

  @Test
  void ratchetFromAMissingReferenceFailsWithSpotlesssMessage() {
    BuildResult result =
        ratchetFixture("sterling { format { ratchetFrom = \"nope\" } }\n")
            .buildAndFail("stlFmtCheck");

    assertThat(result.getOutput()).contains("No such reference 'nope'");
  }

  @Test
  void anEmptyRatchetFromIsRejected() {
    BuildResult result =
        ratchetFixture("sterling { format { ratchetFrom = \"\" } }\n").buildAndFail("stlFmtCheck");

    assertThat(result.getOutput()).contains("sterling.format.ratchetFrom must not be empty");
    assertThat(outcome(result, ":spotlessJavaCheck")).isNull();
  }
}
