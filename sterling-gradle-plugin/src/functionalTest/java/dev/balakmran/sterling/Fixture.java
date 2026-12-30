package dev.balakmran.sterling;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;

/**
 * A throwaway consumer build, run with the configuration cache and strict deprecation checks.
 *
 * <p>Every build runs with {@code --warning-mode=all}, and any Gradle deprecation warning in the
 * output fails the test, except those in {@link #KNOWN_DEPRECATIONS}. That's {@code
 * --warning-mode=fail} with exceptions for third-party plugins Sterling can't fix.
 *
 * <p>Builds run on the matrix cell the {@code functionalTest} task passes in: a Gradle version
 * ({@link #gradleVersion()}) and a Java toolchain ({@link #javaVersion()}), which an init script
 * sets on every project that applies {@code java}. A fixture's own toolchain setting still wins.
 * Consumer builds only see the JDKs the task provides; they never detect or download others.
 */
final class Fixture {
  /**
   * Deprecation warnings from third-party plugins, matched by prefix. Empty since SpotBugs Gradle
   * plugin 6.5.15 stopped calling {@code Configuration.setVisible}. Remove each entry once a
   * release of its plugin fixes it.
   */
  private static final List<String> KNOWN_DEPRECATIONS = List.of();

  private static final String INIT_SCRIPT = ".sterling-toolchain.init.gradle";

  private final Path dir;

  Fixture(Path dir) {
    this.dir = dir;
    file("settings.gradle.kts", "rootProject.name = \"consumer\"\n");
    file(
        INIT_SCRIPT,
        """
        gradle.beforeProject { project ->
            project.plugins.withId('java') {
                project.extensions.getByType(JavaPluginExtension).toolchain
                    .languageVersion.set(JavaLanguageVersion.of(%s))
            }
        }
        """
            .formatted(javaVersion()));
  }

  /**
   * The Gradle version consumer builds run on.
   *
   * @return a version such as {@code 9.0.0}, or blank for the Gradle running the tests
   */
  static String gradleVersion() {
    return System.getProperty("sterling.gradleVersion", "");
  }

  /**
   * The Java toolchain version consumer builds use, such as {@code 21} or {@code 25}.
   *
   * @return the version
   */
  static int javaVersion() {
    return Integer.parseInt(System.getProperty("sterling.javaVersion", "21"));
  }

  Fixture file(String path, String content) {
    Path target = dir.resolve(path);
    try {
      Files.createDirectories(target.getParent());
      Files.writeString(target, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return this;
  }

  String read(String path) {
    try {
      return Files.readString(dir.resolve(path)).replace("\r\n", "\n");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** A JDK home from the functionalTest task, with {@code /} separators for gradle.properties. */
  // JDK 17 for the below-21 failures, the consumer toolchains 21 and 25, and the cell's own.
  private static String installationPaths() {
    return Stream.of(17, 21, 25, javaVersion())
        .distinct()
        .map(Fixture::jdk)
        .collect(Collectors.joining(","));
  }

  static String jdk(int version) {
    String home = System.getProperty("sterling.jdk" + version);
    if (home == null) {
      throw new IllegalStateException("sterling.jdk" + version + " not set");
    }
    return home.replace('\\', '/');
  }

  /**
   * Whether this cell's Gradle runs Isolated Projects the way Sterling tests it: from 9.7.0, where
   * Gradle calls the feature incubating and fails on the first violation.
   *
   * @return true for a blank (latest) Gradle version and for 9.7 and later
   */
  static boolean supportsIsolatedProjects() {
    String version = gradleVersion();
    if (version.isBlank()) {
      return true;
    }
    String[] parts = version.split("\\.", -1);
    int major = Integer.parseInt(parts[0]);
    int minor = Integer.parseInt(parts[1]);
    return major > 9 || (major == 9 && minor >= 7);
  }

  /** A build with Isolated Projects on, which also turns on the configuration cache. */
  BuildResult buildIsolated(String... args) {
    return build(withIsolatedProjects(args));
  }

  /** A failing build with Isolated Projects on. */
  BuildResult buildIsolatedAndFail(String... args) {
    return buildAndFail(withIsolatedProjects(args));
  }

  private static String[] withIsolatedProjects(String... args) {
    List<String> arguments = new ArrayList<>(List.of(args));
    arguments.add("--isolated-projects");
    return arguments.toArray(String[]::new);
  }

  BuildResult build(String... args) {
    return checkDeprecations(LfResult.of(runner(args).build()));
  }

  BuildResult buildAndFail(String... args) {
    return checkDeprecations(LfResult.of(runner(args).buildAndFail()));
  }

  /** A task's outcome, or null when the task wasn't in the build. */
  static TaskOutcome outcome(BuildResult result, String path) {
    BuildTask task = result.task(path);
    return task == null ? null : task.getOutcome();
  }

  private static BuildResult checkDeprecations(BuildResult result) {
    List<String> unexpected =
        result
            .getOutput()
            .lines()
            .filter(line -> line.contains("has been deprecated"))
            // javac's own [removal] warnings, which tests compile on purpose.
            .filter(line -> !line.contains(": warning: [removal] "))
            .filter(line -> KNOWN_DEPRECATIONS.stream().noneMatch(line::startsWith))
            .toList();
    if (!unexpected.isEmpty()) {
      throw new AssertionError(
          "Unexpected Gradle deprecations:\n"
              + String.join("\n", unexpected)
              + "\n\nBuild output:\n"
              + result.getOutput());
    }
    return result;
  }

  /** A build without the configuration cache, so tasks of one build run in turn by default. */
  BuildResult buildWithoutConfigurationCache(String... args) {
    GradleRunner runner = runner(args);
    List<String> arguments = new ArrayList<>(runner.getArguments());
    arguments.removeIf(argument -> argument.startsWith("--configuration-cache"));
    return checkDeprecations(LfResult.of(runner.withArguments(arguments).build()));
  }

  private GradleRunner runner(String... args) {
    List<String> arguments = new ArrayList<>(List.of(args));
    arguments.addAll(
        List.of(
            "--configuration-cache",
            "--configuration-cache-problems=fail",
            "--warning-mode=all",
            // Tests rewrite build scripts between runs; a late file-watching event let Gradle 9.0
            // reuse a stale configuration cache entry.
            "--no-watch-fs",
            "--init-script=" + INIT_SCRIPT,
            "-Dorg.gradle.java.installations.paths=" + installationPaths(),
            "-Dorg.gradle.java.installations.auto-detect=false",
            "-Dorg.gradle.java.installations.auto-download=false"));
    GradleRunner runner =
        GradleRunner.create()
            .withProjectDir(dir.toFile())
            .withPluginClasspath()
            .withArguments(arguments);
    String testKitDir = System.getProperty("sterling.testKitDir", "");
    if (!testKitDir.isBlank()) {
      runner = runner.withTestKitDir(Path.of(testKitDir).toFile());
    }
    return gradleVersion().isBlank() ? runner : runner.withGradleVersion(gradleVersion());
  }
}
