package dev.balakmran.sterling.evals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** The real Sterling checkout, and small fake ones for tests that must not copy it. */
public final class TestRepos {
  private TestRepos() {}

  /** The checkout the build is running in. */
  public static Repo real() {
    return Repo.locate(Path.of(System.getProperty("sterling.evals.repo")), Path.of(""));
  }

  /** A checkout with a wrapper, a version, a fixtures directory and an agent plugin. */
  public static Repo fake(Path root, String version) throws IOException {
    write(root.resolve("version.txt"), version + "\n");
    Files.createDirectories(root.resolve("agent-plugins/evals/fixtures"));
    write(root.resolve("gradlew"), "#!/bin/sh\necho gradlew\n");
    root.resolve("gradlew").toFile().setExecutable(true);
    write(root.resolve("gradlew.bat"), "@echo gradlew\r\n");
    write(root.resolve("gradle/wrapper/gradle-wrapper.jar"), "jar");
    write(
        root.resolve("gradle/wrapper/gradle-wrapper.properties"), "distributionUrl=repo-gradle\n");
    Path plugin = root.resolve("agent-plugins/sterling");
    write(
        plugin.resolve("plugin.json"),
        "{\n  \"name\": \"sterling\",\n  \"version\": \"0.0.1\"\n}\n");
    write(
        plugin.resolve(".claude-plugin/plugin.json"),
        "{\n  \"name\": \"sterling\",\n  \"version\": \"0.0.1\"\n}\n");
    write(
        plugin.resolve(".codex-plugin/plugin.json"),
        "{\n  \"name\": \"sterling\",\n  \"version\": \"0.0.1\"\n}\n");
    write(
        plugin.resolve("skills/adopt/SKILL.md"),
        "---\nname: adopt\nmetadata:\n  sterling-version: \"0.0.1\"\n---\nbody 0.0.1\n");
    return new Repo(root);
  }

  /** Writes a file, creating its directories. */
  public static void write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, text, StandardCharsets.UTF_8);
  }
}
