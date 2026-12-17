package dev.balakmran.sterling.evals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * The Sterling repository the harness runs from, which holds the fixtures, the agent plugin, the
 * schemas and the Gradle wrapper that projects borrow.
 *
 * @param root the repository's root directory
 */
public record Repo(Path root) {

  /**
   * Finds the repository: the given directory, or the first directory from {@code start} upward
   * that holds the harness.
   *
   * @param explicit a {@code --repo} directory, or null to search
   * @param start where to start searching, normally the working directory
   * @return the repository
   * @throws IllegalArgumentException if no repository is found
   */
  public static Repo locate(@Nullable Path explicit, Path start) {
    if (explicit != null) {
      Path root = explicit.toAbsolutePath().normalize();
      if (!isRepo(root)) {
        throw new IllegalArgumentException(root + " is not a Sterling checkout.");
      }
      return new Repo(root);
    }
    for (@Nullable Path dir = start.toAbsolutePath().normalize();
        dir != null;
        dir = dir.getParent()) {
      if (isRepo(dir)) {
        return new Repo(dir);
      }
    }
    throw new IllegalArgumentException(
        "No Sterling checkout above "
            + start.toAbsolutePath().normalize()
            + "; run from one or pass --repo.");
  }

  private static boolean isRepo(Path dir) {
    return Files.isRegularFile(dir.resolve("version.txt"))
        && Files.isDirectory(dir.resolve("agent-plugins/evals/fixtures"));
  }

  /**
   * The fixtures directory.
   *
   * @return {@code agent-plugins/evals/fixtures}
   */
  public Path fixtures() {
    return root.resolve("agent-plugins/evals/fixtures");
  }

  /**
   * The JSON Schemas of the machine-read outputs.
   *
   * @return {@code docs/schemas}
   */
  public Path schemas() {
    return root.resolve("docs/schemas");
  }

  /**
   * The agent plugin as committed.
   *
   * @return {@code agent-plugins/sterling}
   */
  public Path plugin() {
    return root.resolve("agent-plugins/sterling");
  }

  /**
   * Sterling's version, which a skill applies unless a run says otherwise.
   *
   * @return the contents of {@code version.txt}, trimmed
   * @throws IOException if the file can't be read
   */
  public String version() throws IOException {
    return Files.readString(root.resolve("version.txt"), StandardCharsets.UTF_8).trim();
  }

  /**
   * Resolves a fixture argument: a name under {@code fixtures/}, or the path of a project.
   *
   * @param fixture the argument, such as {@code brownfield-service} or {@code unsupported/gradle-8}
   * @return the fixture's directory, or empty when neither exists
   */
  public Optional<Path> fixture(String fixture) {
    Path named = fixtures().resolve(fixture).normalize();
    if (named.startsWith(fixtures()) && Files.isDirectory(named)) {
      return Optional.of(named);
    }
    Path path = Path.of(fixture).toAbsolutePath().normalize();
    return Files.isDirectory(path) ? Optional.of(path) : Optional.empty();
  }
}
