package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs one skill's scripts, Java source files, against throwaway projects with a real Gradle
 * wrapper, as an agent would: {@code java <skill>/scripts/<Script>.java <args>}. They run on JDK
 * 21, the lowest the skills support for Gradle. The tag is: CI runs only these tests when only the
 * skills change.
 */
@Tag("scripts")
abstract class ScriptTest {
  static final Path SKILLS =
      Path.of(System.getProperty("sterling.agentPlugins"), "sterling/skills");
  private static final Path WRAPPER = Path.of(System.getProperty("sterling.wrapper"));

  private final String skill;
  private Path scripts = Path.of("");

  @TempDir Path temp;

  /** The project, in a directory whose name has a space, as a Windows user's often does. */
  Path dir = Path.of("");

  ScriptTest(String skill) {
    this.skill = skill;
  }

  // The skill is copied to a path with a space too, so a script finds its init script there.
  @BeforeEach
  final void directories() throws IOException {
    dir = Files.createDirectories(temp.resolve("a project"));
    scripts = Files.createDirectories(temp.resolve("a skill").resolve("scripts"));
    try (Stream<Path> files = Files.list(SKILLS.resolve(skill).resolve("scripts"))) {
      for (Path file : files.toList()) {
        Files.copy(file, scripts.resolve(file.getFileName().toString()));
      }
    }
  }

  record Run(int exitCode, String output) {}

  // A one-module Java build with Sterling's own wrapper, at the Gradle version under test.
  final void javaProject() {
    write("settings.gradle.kts", "rootProject.name = \"consumer\"\n");
    write("build.gradle.kts", "plugins { java }\n");
    // One build per daemon, so the tests leave no daemons behind.
    write("gradle.properties", "org.gradle.daemon=false\norg.gradle.configuration-cache=true\n");
    copy("gradlew");
    copy("gradlew.bat");
    copy("gradle/wrapper/gradle-wrapper.jar");
    copy("gradle/wrapper/gradle-wrapper.properties");
    dir.resolve("gradlew").toFile().setExecutable(true);
    String version = Fixture.gradleVersion();
    if (!version.isBlank()) {
      // Nightlies, whose version ends in a timestamp, are in a directory of their own.
      String directory =
          version.matches(".*-\\d{14}[+-]\\d{4}") ? "distributions-snapshots" : "distributions";
      write(
          "gradle/wrapper/gradle-wrapper.properties",
          read("gradle/wrapper/gradle-wrapper.properties")
              .replaceAll(
                  "distributions/gradle-[0-9.]+-(bin|all)\\.zip",
                  directory + "/gradle-" + version + "-bin.zip"));
    }
  }

  final Run run(String script, String... args) {
    return run(Map.of(), script, args);
  }

  final Run run(Map<String, String> environment, String script, String... args) {
    String java = Path.of(Fixture.jdk(21), "bin", "java").toString();
    List<String> command = new ArrayList<>(List.of(java, scripts.resolve(script).toString()));
    command.addAll(List.of(args));
    ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile());
    builder.redirectErrorStream(true);
    builder.environment().put("JAVA_HOME", Fixture.jdk(21));
    builder.environment().putAll(environment);
    try {
      Process process = builder.start();
      String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      assertThat(process.waitFor(10, TimeUnit.MINUTES)).describedAs(script + " finished").isTrue();
      Run run = new Run(process.exitValue(), output);
      assertOutputMeetsItsSchema(script, run);
      return run;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  final void copy(String path) {
    try {
      Path target = dir.resolve(path);
      Files.createDirectories(target.getParent());
      Files.copy(WRAPPER.resolve(path), target, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  final void write(String path, String content) {
    try {
      Path target = dir.resolve(path);
      Files.createDirectories(target.getParent());
      Files.writeString(target, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  final String read(String path) {
    String text;
    try {
      text = Files.readString(dir.resolve(path));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    String name = Path.of(path).getFileName().toString();
    if (name.equals("outcomes.json") || name.equals("cves.json")) {
      JsonSchemas.assertValid(name.replace(".json", ".v1.schema.json"), text);
    }
    return text;
  }

  // What Detect.java and Coverage.java print is read by the skills, so it must meet its schema.
  private static void assertOutputMeetsItsSchema(String script, Run run) {
    String schema;
    String start;
    if (script.equals("Detect.java") && (run.exitCode() == 0 || run.exitCode() == 3)) {
      schema = "detect.v1.schema.json";
      start = "{\"supported\":";
    } else if (script.equals("Coverage.java") && run.exitCode() == 0) {
      schema = "coverage.v1.schema.json";
      start = "{\"instruction\":";
    } else {
      return;
    }
    List<String> documents = run.output().lines().filter(line -> line.startsWith(start)).toList();
    assertThat(documents).describedAs(script + "'s JSON in " + run.output()).hasSize(1);
    JsonSchemas.assertValid(schema, documents.get(0));
  }
}
