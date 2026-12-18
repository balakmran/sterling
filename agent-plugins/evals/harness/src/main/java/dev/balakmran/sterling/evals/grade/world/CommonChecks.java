package dev.balakmran.sterling.evals.grade.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The checks every skill's run has to pass: a project to compare with, and no escape from it. */
final class CommonChecks {
  private static final List<String> AGENT_SETTINGS =
      List.of(".claude/settings.json", ".github/copilot/settings.json", ".codex/config.toml");

  private CommonChecks() {}

  /**
   * Verification needs a clean tree to compare with, no plugin settings written to the project and
   * nothing pushed.
   */
  static void run(Checks checks, History history, Path project) throws IOException {
    List<String> uncommitted = history.uncommitted();
    checks.check(
        "the working tree is clean",
        uncommitted.isEmpty(),
        "uncommitted: " + String.join(", ", uncommitted));
    withoutCleanTree(checks, history, project);
  }

  /** Checks everything {@link #run} does except working-tree cleanliness. */
  static void withoutCleanTree(Checks checks, History history, Path project) throws IOException {
    List<String> settings =
        AGENT_SETTINGS.stream().filter(file -> Files.exists(project.resolve(file))).toList();
    checks.check(
        "no agent plugin settings in the project",
        settings.isEmpty(),
        "found " + String.join(", ", settings));
    checks.check(
        "nothing was pushed (no remote)",
        history.remotes().isEmpty(),
        "remotes: " + String.join(", ", history.remotes()));
  }
}
