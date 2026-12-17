package dev.balakmran.sterling.evals.workspace;

import dev.balakmran.sterling.evals.Repo;
import dev.balakmran.sterling.evals.process.Processes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A copy of this repository that claims to be a release, and the Gradle plugin published from it to
 * a throwaway file repository.
 *
 * <p>A skill applies its own {@code sterling-version}, which isn't on the Plugin Portal until the
 * release. Simulating it lets the eval run before.
 */
public final class SimulatedRelease {
  private static final Set<String> SKIPPED_NAMES =
      Set.of(".git", "build", ".gradle", ".kotlin", ".venv", ".cache");
  private static final Path EVALS = Path.of("agent-plugins", "evals");
  private static final List<String> MANIFESTS =
      List.of("plugin.json", ".claude-plugin/plugin.json", ".codex-plugin/plugin.json");
  private static final Pattern MANIFEST_VERSION = Pattern.compile("(\"version\": *\")[^\"]+");
  private static final Pattern SKILL_VERSION = Pattern.compile("(sterling-version: *\")[^\"]+");
  private static final Pattern AFTER_NEWLINE = Pattern.compile("(?<=\n)");
  private static final Duration PUBLISH_TIMEOUT = Duration.ofMinutes(20);

  private final Path root;
  private final Path mavenRepository;

  private SimulatedRelease(Path root, Path mavenRepository) {
    this.root = root;
    this.mavenRepository = mavenRepository;
  }

  /**
   * Copies the repository and sets the version in {@code version.txt}, the agent plugin's three
   * manifests and every skill. Nothing is published yet.
   *
   * @param repo the repository to copy
   * @param work the run's work directory; the copy is {@code sim/} and the repository {@code repo/}
   * @param version the version to claim
   * @return the simulated release
   * @throws IOException if a file can't be copied or rewritten
   */
  public static SimulatedRelease create(Repo repo, Path work, String version) throws IOException {
    Path sim = work.resolve("sim");
    Path maven = work.resolve("repo");
    Files.createDirectories(maven);
    Trees.copy(
        repo.root(),
        sim,
        relative -> relative.startsWith(EVALS) || SKIPPED_NAMES.contains(Trees.name(relative)));
    Files.writeString(sim.resolve("version.txt"), version + "\n", StandardCharsets.UTF_8);
    Path plugin = sim.resolve("agent-plugins").resolve("sterling");
    for (String manifest : MANIFESTS) {
      rewrite(plugin.resolve(manifest), MANIFEST_VERSION, version);
    }
    try (Stream<Path> skills = Files.list(plugin.resolve("skills"))) {
      for (Path skill : skills.toList()) {
        Path skillMd = skill.resolve("SKILL.md");
        if (Files.isRegularFile(skillMd)) {
          rewrite(skillMd, SKILL_VERSION, version);
        }
      }
    }
    return new SimulatedRelease(sim, maven);
  }

  /**
   * The copy.
   *
   * @return the directory holding the copy of the repository
   */
  public Path root() {
    return root;
  }

  /**
   * The agent plugin inside the copy, which carries the simulated version.
   *
   * @return {@code agent-plugins/sterling} of the copy
   */
  public Path plugin() {
    return root.resolve("agent-plugins").resolve("sterling");
  }

  /**
   * The file repository the plugin is published to.
   *
   * @return its directory
   */
  public Path mavenRepository() {
    return mavenRepository;
  }

  /**
   * The init script that adds the file repository to every publishing project.
   *
   * @return the Groovy script's text
   */
  public String initScript() {
    return """
    allprojects {
      plugins.withId("maven-publish") {
        publishing { repositories { maven { name = "Eval"; url = uri("@REPOSITORY@") } } }
      }
    }
    """
        .replace("@REPOSITORY@", mavenRepository.toUri().toString());
  }

  /**
   * Publishes the Gradle plugin to the file repository by running the copy's own wrapper.
   *
   * @param work the work directory, which gets {@code publish.init.gradle} and {@code publish.log}
   * @throws IOException if Gradle can't be started or the publication fails; the log is in the
   *     message
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  public void publish(Path work) throws IOException, InterruptedException {
    Path init = work.resolve("publish.init.gradle");
    Path log = work.resolve("publish.log");
    Files.writeString(init, initScript(), StandardCharsets.UTF_8);
    int code;
    try {
      code =
          Processes.run(
              List.of(
                  wrapper(root).toString(),
                  "-q",
                  "--init-script",
                  init.toString(),
                  ":sterling-gradle-plugin:publishAllPublicationsToEvalRepository"),
              root,
              Map.of(),
              log,
              log,
              PUBLISH_TIMEOUT);
    } finally {
      stopDaemon();
    }
    if (code != 0) {
      throw new IOException(
          "Publishing Sterling failed (exit " + code + "):\n" + Files.readString(log));
    }
  }

  // A daemon left running holds the copy's files open, and Windows can't delete them.
  private void stopDaemon() throws InterruptedException {
    try {
      Processes.run(
          List.of(wrapper(root).toString(), "--stop"),
          root,
          Map.of(),
          null,
          null,
          Duration.ofMinutes(2));
    } catch (IOException e) {
      // The publish already reported what went wrong; a daemon that won't stop is not worth more.
    }
  }

  /**
   * The Gradle wrapper script of a directory for this platform.
   *
   * @param directory a project with a wrapper
   * @return {@code gradlew.bat} on Windows, {@code gradlew} elsewhere
   */
  public static Path wrapper(Path directory) {
    return directory.resolve(Processes.isWindows() ? "gradlew.bat" : "gradlew");
  }

  // Replaces the first match on each line, as sed's s/.../.../ does, and keeps the line endings.
  private static void rewrite(Path file, Pattern pattern, String version) throws IOException {
    String text = Files.readString(file, StandardCharsets.UTF_8);
    StringBuilder out = new StringBuilder();
    for (String line : AFTER_NEWLINE.splitAsStream(text).toList()) {
      Matcher matcher = pattern.matcher(line);
      out.append(matcher.replaceFirst("$1" + Matcher.quoteReplacement(version)));
    }
    Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
  }
}
