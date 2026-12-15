package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirDeletionStrategy;

/** Error Prone kept loaded between the compilations one compiler process runs. */
class ErrorProneLoaderTest {
  private static final String JSPECIFY = System.getProperty("sterling.jspecifyVersion");
  private static final String LOADER = ":stlErrorProneLoader";
  // Not Error Prone's plugin class: javac creates every plugin on the path, started or not.
  private static final String ERROR_PRONE = "com.google.errorprone.scanner.BuiltInCheckerSuppliers";
  private static final String ERROR_PRONE_PLUGIN = "com.google.errorprone.ErrorProneJavacPlugin";
  private static final String NULL_AWAY = "com.uber.nullaway.NullAway";
  private static final String LOADERS = "dev.balakmran.sterling.errorprone.loaders";
  private static final String PLUGIN = "dev.balakmran.sterling.javac.SharedErrorProne";

  // toString() without @Override is Error Prone's; length() is NullAway's.
  private static final String FINDINGS =
      """
      package app;

      import org.jspecify.annotations.NullMarked;
      import org.jspecify.annotations.Nullable;

      @NullMarked
      public class %s {
        static @Nullable String find() {
          return null;
        }

        public int length() {
          return find().length();
        }

        public String toString() {
          return "app";
        }
      }
      """;

  // The compiler process outlives the build with its log open, which Windows then can't delete.
  @TempDir(deletionStrategy = TempDirDeletionStrategy.IgnoreFailures.class)
  Path dir;

  // Logs each class the compiler process loads, one file per process.
  private Fixture fixture(String extra) {
    return new Fixture(dir)
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }

            repositories { mavenCentral() }

            sterling { profile = dev.balakmran.sterling.Profile.LENIENT }

            tasks.withType<JavaCompile>().configureEach {
                options.isFork = true
                options.forkOptions.jvmArgs!!.add("-Xlog:class+load:file=%s/classes-%%p.log")
            }

            """
                    .formatted(dir.toAbsolutePath().toString().replace('\\', '/'))
                + extra)
        .file("src/main/java/app/App.java", FINDINGS.formatted("App"))
        .file("src/test/java/app/AppTest.java", FINDINGS.formatted("AppTest"));
  }

  @Test
  void twoCompilationsLoadErrorProneAndNullAwayOnceAndReportTheSame() {
    BuildResult result = fixture("").build("compileTestJava");

    assertThat(outcome(result, LOADER)).isEqualTo(TaskOutcome.SUCCESS);
    assertFindings(result);
    assertThat(timesLoaded(PLUGIN)).isEqualTo(2);
    assertThat(timesLoaded(ERROR_PRONE)).isEqualTo(1);
    assertThat(timesLoaded(NULL_AWAY)).isEqualTo(1);
  }

  @Test
  void errorProneTheProjectDeclaresIsStillLoadedOnce() {
    Fixture fixture =
        fixture(
            """
            dependencies { errorprone("com.google.errorprone:error_prone_core:%s") }
            """
                .formatted(System.getProperty("sterling.errorproneVersion")));

    BuildResult result = fixture.build("compileTestJava");

    assertFindings(result);
    assertThat(timesLoaded(PLUGIN)).isEqualTo(2);
    assertThat(timesLoaded(ERROR_PRONE)).isEqualTo(1);
  }

  @Test
  void aJarGradleDidNotDownloadIsLoadedAgainEachTime() {
    Fixture fixture =
        fixture(
            """
            val checks = tasks.register<Jar>("checks") { archiveBaseName = "checks" }
            dependencies { errorprone(files(checks)) }
            """);

    BuildResult result = fixture.build("compileTestJava");

    assertFindings(result);
    assertThat(timesLoaded(ERROR_PRONE)).isEqualTo(2);
    assertThat(timesLoaded(NULL_AWAY)).isEqualTo(2);
  }

  @Test
  void aClosedJavacStillRunsErrorProne() {
    Fixture fixture =
        fixture(
            """
            tasks.withType<JavaCompile>().configureEach {
                options.forkOptions.jvmArgumentProviders.removeIf {
                    it.asArguments().any { flag -> "javac.processing=" in flag && "opens" in flag }
                }
                options.forkOptions.jvmArgs!!.add("-Ddev.balakmran.sterling.errorprone.share=true")
            }
            """);

    BuildResult result = fixture.build("compileTestJava");

    assertFindings(result);
    assertThat(timesLoaded(ERROR_PRONE)).isEqualTo(2);
    // Once by javac for each compilation: no shared loader is made when it can't be used.
    assertThat(timesLoaded(ERROR_PRONE_PLUGIN)).isEqualTo(2);
  }

  @Test
  void aCompilationInsideTheGradleDaemonLeavesItsSystemPropertiesAlone() {
    Fixture fixture =
        fixture(
            """
            // The daemon's own version, or Gradle would start a compiler process.
            java.toolchain.languageVersion =
                JavaLanguageVersion.of(JavaVersion.current().majorVersion)

            tasks.withType<JavaCompile>().configureEach {
                options.isFork = false
                doLast {
                    println("forked: " + (this as JavaCompile).options.isFork)
                    println("loaders: " + System.getProperties().containsKey("%s"))
                }
            }
            """
                .formatted(LOADERS));
    // What Error Prone needs in the daemon, and the package other processors have it open.
    fixture.file(
        "gradle.properties", "org.gradle.jvmargs=" + String.join(" ", javacFlags()) + "\n");

    BuildResult result = fixture.build("compileTestJava");

    assertFindings(result);
    assertThat(result.getOutput())
        .contains("forked: false", "loaders: false")
        .doesNotContain("forked: true", "loaders: true");
  }

  private static List<String> javacFlags() {
    Stream<String> exports =
        Stream.of("api", "file", "main", "model", "parser", "processing", "tree", "util")
            .map(name -> "--add-exports=jdk.compiler/com.sun.tools.javac." + name + "=ALL-UNNAMED");
    Stream<String> opens =
        Stream.of("code", "comp", "processing")
            .map(name -> "--add-opens=jdk.compiler/com.sun.tools.javac." + name + "=ALL-UNNAMED");
    return Stream.concat(exports, opens).toList();
  }

  @Test
  void withErrorProneOffTheJarIsNeitherWrittenNorOnThePath() {
    BuildResult result =
        fixture(
                """
                sterling { errorProne { enabled = false } }
                dependencies { compileOnly("org.jspecify:jspecify:%s") }
                dependencies { testCompileOnly("org.jspecify:jspecify:%s") }
                """
                    .formatted(JSPECIFY, JSPECIFY))
            .build("compileTestJava");

    assertThat(outcome(result, LOADER)).isNull();
    assertThat(timesLoaded(PLUGIN)).isZero();
    assertThat(result.getOutput()).doesNotContain("[MissingOverride]");
  }

  private static void assertFindings(BuildResult result) {
    for (String file : new String[] {"App.java", "AppTest.java"}) {
      assertThat(result.getOutput())
          .containsPattern(file + ":\\d+: warning: \\[MissingOverride\\]")
          .containsPattern(file + ":\\d+: warning: \\[NullAway\\]");
    }
  }

  private long timesLoaded(String className) {
    try (Stream<Path> logs = Files.list(dir)) {
      return logs.filter(log -> log.getFileName().toString().startsWith("classes-"))
          .flatMap(ErrorProneLoaderTest::lines)
          .filter(line -> line.contains(" " + className + " source:"))
          .count();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Stream<String> lines(Path log) {
    try {
      return Files.readAllLines(log).stream();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
