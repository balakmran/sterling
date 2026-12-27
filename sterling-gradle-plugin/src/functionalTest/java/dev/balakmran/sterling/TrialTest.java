package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The trial init script, {@code docs/sterling-trial.init.gradle}, on builds without Sterling. */
class TrialTest {
  // An Error Prone error, a SpotBugs finding and a null path, in a package that isn't marked.
  private static final String ORDERS =
      """
      package shop;

      public class Orders {
        public String find(String id) {
          return id.isEmpty() ? null : id;
        }

        public void check(int total) {
          if (total < 0) {
            new IllegalArgumentException("negative");
          }
        }

        public void export(java.io.File file) {
            file.delete( );
        }
      }
      """;

  private static final String CLEAN =
      """
      package %s;

      public class Clean {
        public int one() {
          return 1;
        }
      }
      """;

  private static final String JUNIT =
      """
      testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }
      """;

  @TempDir Path temp;

  private Path dir() {
    return temp.resolve("project");
  }

  private Fixture project(String build) {
    return new Fixture(dir())
        .file("build.gradle.kts", build)
        .file("src/main/java/shop/Orders.java", ORDERS);
  }

  private static String java(String rest) {
    return "plugins { java }\n\nrepositories { mavenCentral() }\n\n" + rest;
  }

  // The published script, with the plugin under test in place of the released one.
  private String[] trial(String... args) {
    try {
      String script = Files.readString(Path.of(System.getProperty("sterling.trialScript")));
      String released = "\"dev.balakmran.sterling:sterling-gradle-plugin:$sterlingVersion\"";
      assertThat(script).containsOnlyOnce(released);
      Path copy = temp.resolve("trial.init.gradle");
      Files.writeString(copy, script.replace(released, "project.files(" + pluginClasspath() + ")"));
      List<String> all = new ArrayList<>(List.of("--init-script=" + copy, "stlTrial"));
      all.addAll(Arrays.asList(args));
      return all.toArray(String[]::new);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // The classpath that TestKit's withPluginClasspath reads, as a list of Groovy strings.
  private static String pluginClasspath() throws IOException {
    try (InputStream in =
        TrialTest.class.getResourceAsStream("/plugin-under-test-metadata.properties")) {
      Properties metadata = new Properties();
      metadata.load(in);
      return Arrays.stream(
              metadata
                  .getProperty("implementation-classpath")
                  .split(java.io.File.pathSeparator, -1))
          .map(path -> "'" + path.replace('\\', '/') + "'")
          .collect(Collectors.joining(", "));
    }
  }

  // Every file outside build directories and Gradle's own cache, with its content.
  private Map<String, String> files() {
    try (Stream<Path> files = Files.walk(dir())) {
      Map<String, String> contents = new TreeMap<>();
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        String path = dir().relativize(file).toString().replace('\\', '/');
        if (!path.matches("(.*/)?(build|\\.gradle)/.*")) {
          contents.put(path, Files.readString(file, StandardCharsets.ISO_8859_1));
        }
      }
      return contents;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Test
  void printsWhatEachToolFindsAndChangesNoFile() {
    Fixture project = project(java(JUNIT));
    Map<String, String> before = files();

    BuildResult first = project.build(trial());

    assertThat(outcome(first, ":stlTrial")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(first.getOutput())
        .contains("trial: consumer")
        .containsPattern("Error Prone  \\d+ findings?: .*DeadException 1")
        .contains("NullAway     1 finding, with every package treated as @NullMarked")
        .containsPattern("SpotBugs     \\d+ findings?: .*RV_RETURN_VALUE_IGNORED_BAD_PRACTICE 1")
        .contains("Formatting   1 of 1 files would be reformatted (Google style)")
        .contains("src/main/java/shop/Orders.java:5 [NullAway] returning @Nullable expression");
    assertThat(files()).isEqualTo(before);

    BuildResult second = project.build(trial());

    assertThat(second.getOutput())
        .contains("Reusing configuration cache.")
        .contains("NullAway     1 finding,");
  }

  @Test
  void aBuildWithoutTheScriptIsAsItWas() {
    Fixture project = project(java(""));
    project.build(trial());

    BuildResult result = project.build("build");

    assertThat(result.getOutput()).doesNotContain("stl").doesNotContain("[NullAway]");
    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void aFailingTestAndTheProjectsOwnWerrorDoNotFailIt() {
    BuildResult result =
        project(
                java(
                    JUNIT
                        + """
                        tasks.compileJava { options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror")) }
                        """))
            .file(
                "src/test/java/shop/OrdersTest.java",
                """
                package shop;

                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.Test;

                class OrdersTest {
                  @Test
                  void finds() {
                    assertEquals("a", new Orders().find("b"));
                  }
                }
                """)
            .build(trial());

    assertThat(result.getOutput())
        .containsPattern(
            "Coverage     \\d+\\.\\d% of instructions, \\d+\\.\\d% of branches \\(1 failed test may"
                + " lower it\\)")
        .contains("NullAway     1 finding,");
  }

  @Test
  void leavingTheTestsOutLeavesCoverageOut() {
    BuildResult result =
        project(java(JUNIT))
            .file("src/test/java/shop/Clean.java", CLEAN.formatted("shop"))
            .build(trial("-x", "test"));

    assertThat(outcome(result, ":test")).isNull();
    assertThat(result.getOutput()).contains("Coverage     not measured: no tests ran");
  }

  @Test
  void aJava17ToolchainIsCompiledForJava17WithANewerJdk() throws IOException {
    BuildResult result =
        project(java("java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }\n"))
            .build(trial());

    assertThat(result.getOutput())
        .contains("The root project has a Java 17 toolchain")
        .contains("NullAway     1 finding,");
    byte[] classFile =
        Files.readAllBytes(dir().resolve("build/classes/java/main/shop/Orders.class"));
    assertThat(classFile[7]).describedAs("class file major version").isEqualTo((byte) 61);
  }

  @Test
  void codeIndentedByFourIsComparedWithAospStyle() {
    BuildResult result =
        new Fixture(dir())
            .file("build.gradle.kts", java(""))
            .file("src/main/java/shop/Clean.java", CLEAN.formatted("shop").replace("  ", "    "))
            .build(trial());

    assertThat(result.getOutput())
        .contains("Formatting   0 of 1 files would be reformatted (AOSP style)");
  }

  @Test
  void aMultiModuleBuildGetsOneSummaryAndKeepsItsOwnSetup() {
    BuildResult result =
        new Fixture(dir())
            .file(
                "settings.gradle.kts",
                """
                rootProject.name = "shop"
                include("orders", "formatted", "bugs", "gated", "docs")
                """)
            .file("orders/build.gradle.kts", java(""))
            .file("orders/src/main/java/shop/Orders.java", ORDERS)
            .file(
                "formatted/build.gradle.kts",
                """
                plugins {
                    java
                    id("com.diffplug.spotless")
                }

                repositories { mavenCentral() }

                spotless { java { googleJavaFormat() } }
                """)
            .file("formatted/src/main/java/formatted/Clean.java", CLEAN.formatted("formatted"))
            .file(
                "bugs/build.gradle.kts",
                "plugins {\n    java\n    id(\"com.github.spotbugs\")\n}\n")
            .file(
                "gated/build.gradle.kts",
                "plugins {\n    java\n    id(\"dev.balakmran.sterling\")\n}\n")
            .file("docs/build.gradle.kts", "plugins { base }\n")
            .build(trial());

    assertThat(result.getOutput())
        .contains("trial: shop")
        .contains("orders/src/main/java/shop/Orders.java:5 [NullAway]")
        .contains("Formatting   1 of 1 files would be reformatted")
        .contains(":formatted formats Java with its own Spotless setup, so that wasn't checked.")
        .contains(":bugs was skipped: it applies com.github.spotbugs, which Sterling replaces.")
        .contains(":gated was skipped: it already applies Sterling. Run stlCheck there instead.");
    assertThat(outcome(result, ":formatted:spotbugsMain")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":bugs:compileJava")).isNull();
  }

  @Test
  void aWerrorInAFixedListOrFromAnArgumentProviderDoesNotFailIt() {
    for (String werror :
        List.of(
            "options.compilerArgs = listOf(\"-Xlint:all\", \"-Werror\")",
            "options.compilerArgumentProviders.add(CommandLineArgumentProvider {"
                + " listOf(\"-Werror\") })")) {
      BuildResult result =
          project(java("tasks.compileJava { " + werror + " }\n")).build(trial("--rerun-tasks"));

      assertThat(result.getOutput()).describedAs(werror).contains("NullAway     1 finding,");
    }
  }

  @Test
  void theProjectsOwnCoverageRulesAndReportLocationDoNotFailOrHideCoverage() {
    BuildResult result =
        project(
                "plugins {\n    java\n    jacoco\n}\n\nrepositories { mavenCentral() }\n\n"
                    + JUNIT
                    + """
                    tasks.jacocoTestReport {
                        reports.xml.outputLocation = layout.buildDirectory.file("coverage/jacoco.xml")
                    }

                    tasks.jacocoTestCoverageVerification {
                        violationRules { rule { limit { minimum = "0.99".toBigDecimal() } } }
                    }
                    """)
            .file(
                "src/test/java/shop/OrdersTest.java",
                """
                package shop;

                import org.junit.jupiter.api.Test;

                class OrdersTest {
                  @Test
                  void finds() {
                    new Orders().find("b");
                  }
                }
                """)
            .build(trial());

    assertThat(result.getOutput())
        .containsPattern("Coverage     \\d+\\.\\d% of instructions, \\d+\\.\\d% of branches");
  }

  @Test
  void springsNullAwaySnippetNeitherFailsItNorHidesTheOtherChecks() {
    BuildResult result =
        project(
                """
                import net.ltgt.gradle.errorprone.errorprone

                plugins {
                    java
                    id("net.ltgt.errorprone")
                }

                repositories { mavenCentral() }

                tasks.withType<JavaCompile>().configureEach {
                    options.errorprone {
                        disableAllChecks = true
                        option("NullAway:OnlyNullMarked", "true")
                        error("NullAway")
                        errorproneArgs.add("-Xep:DeadException:ERROR")
                    }
                }
                """)
            .build(trial());

    assertThat(result.getOutput())
        .contains("NullAway     1 finding,")
        .containsPattern("Error Prone  \\d+ findings?: .*DeadException 1");
  }

  @Test
  void onlyTestsThatRanCountAsFailed() {
    BuildResult result =
        project(java(JUNIT))
            .file(
                "build/test-results/integrationTest/TEST-old.xml",
                "<testsuite name=\"old\" tests=\"3\" failures=\"3\" errors=\"0\">\n</testsuite>\n")
            .file(
                "src/test/java/shop/OrdersTest.java",
                """
                package shop;

                import org.junit.jupiter.api.Test;

                class OrdersTest {
                  @Test
                  void finds() {
                    new Orders().find("b");
                  }
                }
                """)
            .build(trial());

    assertThat(result.getOutput()).contains("% of branches").doesNotContain("may lower it");
  }

  @Test
  void aSingleModulesNotesCallItTheRootProject() {
    BuildResult result =
        project(
                """
                plugins {
                    java
                    id("com.diffplug.spotless")
                }

                repositories { mavenCentral() }

                spotless { java { googleJavaFormat() } }
                """)
            .build(trial());

    assertThat(result.getOutput())
        .contains("- The root project formats Java with its own Spotless setup,");
  }

  @Test
  void quietOutputStillSaysThatKotlinSourcesAreNotChecked() {
    BuildResult result =
        project(
                """
                plugins {
                    java
                    kotlin("jvm") version "2.4.21"
                }

                repositories { mavenCentral() }
                """)
            .build(trial("--quiet"));

    assertThat(result.getOutput())
        .contains("- The root project has the Kotlin plugin: only its Java sources were checked.");
  }

  @Test
  void aFileOutsideTheModuleKeepsItsAbsolutePath() throws IOException {
    Path outside = Files.createDirectories(temp.resolve("outside/shop")).resolve("Orders.java");
    Files.writeString(outside, ORDERS);

    BuildResult result =
        new Fixture(dir())
            .file("settings.gradle.kts", "rootProject.name = \"shop\"\ninclude(\"orders\")\n")
            .file(
                "orders/build.gradle.kts",
                java("sourceSets.main { java.srcDir(\"../../outside\") }\n"))
            .build(trial("-x", "spotlessJava"));

    assertThat(result.getOutput())
        .containsPattern("(?m)^    (/|[A-Z]:/).*outside/shop/Orders\\.java:5 \\[NullAway]")
        .doesNotContain("orders//");
  }

  @Test
  void aBuildWithoutJavaSaysThereIsNothingToTry() {
    BuildResult result =
        new Fixture(dir()).file("build.gradle.kts", "plugins { base }\n").build(trial());

    assertThat(result.getOutput())
        .contains("No module to try: Sterling checks modules that apply the java plugin.");
  }
}
