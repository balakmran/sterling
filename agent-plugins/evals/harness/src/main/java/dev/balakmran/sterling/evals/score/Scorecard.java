package dev.balakmran.sterling.evals.score;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.Repo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Pattern;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.jspecify.annotations.Nullable;

/**
 * Where a run's results go and how they get there: {@code <results>/<run>/trial-<n>/} for each
 * trial, with {@code summary.json} and {@code summary.md} at the top.
 */
public final class Scorecard {
  /** The files of a trial's work directory that go into its results, when they exist. */
  public static final List<String> FILES =
      List.of(
          "transcript.jsonl",
          "raw-agent.log",
          "copilot-usage.json",
          "codex-last-message.txt",
          "normalized.json",
          "checks.json",
          "meta.json",
          "verify.txt",
          "broken.txt",
          "prompt.txt");

  private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
  private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9._-]+");

  private Scorecard() {}

  /**
   * The directory a scorecard is written to.
   *
   * @param base the directory that holds scorecards
   * @param time when the run started, in local time
   * @param sha the short commit of the Sterling checkout
   * @return {@code <base>/<yyyyMMdd-HHmmss>-<sha>}
   */
  public static Path directory(Path base, LocalDateTime time, String sha) {
    return base.resolve(STAMP.format(time) + "-" + sha);
  }

  /**
   * The name of a run's directory.
   *
   * @param skill the skill under test
   * @param fixture the fixture as the user named it: a name, or the path of a project
   * @param profile the profile the run set, or null
   * @return {@code <skill>-<fixture>[-<profile>]}, safe as a directory name
   */
  public static String runName(String skill, String fixture, @Nullable String profile) {
    String name = skill + "-" + UNSAFE.matcher(fixture).replaceAll("-");
    name = name.replaceAll("-+$", "");
    return profile == null ? name : name + "-" + profile;
  }

  /**
   * The directory of one trial.
   *
   * @param results the scorecard's directory
   * @param runName the run's name
   * @param trial the number of the trial, from 1
   * @return {@code <results>/<run>/trial-<n>}
   */
  public static Path trialDirectory(Path results, String runName, int trial) {
    return results.resolve(runName).resolve("trial-" + trial);
  }

  /**
   * Copies what a trial left into its results directory, and bundles the project's history. The
   * project itself is not copied: the bundle is what represents it.
   *
   * @param work the trial's work directory
   * @param trialDirectory where its results go
   * @throws IOException if a file can't be copied
   */
  public static void collect(Path work, Path trialDirectory) throws IOException {
    Files.createDirectories(trialDirectory);
    for (String name : FILES) {
      Path file = work.resolve(name);
      if (Files.isRegularFile(file)) {
        Files.copy(file, trialDirectory.resolve(name), StandardCopyOption.REPLACE_EXISTING);
      }
    }
    RepoBundle.write(work.resolve("project"), trialDirectory.resolve("repo.bundle"));
  }

  /**
   * Writes {@code summary.json} and {@code summary.md}.
   *
   * @param results the scorecard's directory
   * @param summary the scorecard
   * @throws IOException if a file can't be written
   */
  public static void write(Path results, Summary summary) throws IOException {
    Files.createDirectories(results);
    Json.write(results.resolve("summary.json"), summary);
    Files.writeString(
        results.resolve("summary.md"),
        String.join("\n", SummaryMarkdown.render(summary)) + "\n",
        StandardCharsets.UTF_8);
  }

  /**
   * The short commit of a checkout, to name a scorecard by.
   *
   * @param repo the Sterling checkout
   * @return the first seven characters of {@code HEAD}, or {@code nogit} when the checkout isn't a
   *     git repository or has no commits
   */
  public static String shortSha(Repo repo) {
    if (!Files.exists(repo.root().resolve(".git"))) {
      return "nogit";
    }
    try (Git git = Git.open(repo.root().toFile())) {
      Repository repository = git.getRepository();
      @Nullable ObjectId head = repository.resolve("HEAD");
      return head == null ? "nogit" : head.abbreviate(7).name();
    } catch (IOException e) {
      return "nogit";
    }
  }
}
