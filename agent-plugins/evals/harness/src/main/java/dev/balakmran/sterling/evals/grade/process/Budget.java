package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.Repo;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * How much a run may use before it counts as thrashing: turns, and the most times the same Gradle
 * command may be run. The defaults are per skill, generous because an agent that fixes in rounds
 * runs the gate once per round; a fixture overrides either in {@code .eval/budget.json}, as {@code
 * {"turns": 80, "repeatedGradleCalls": 20}}.
 *
 * @param turns the most turns
 * @param repeatedGradleCalls the most times one Gradle command may be run
 */
record Budget(int turns, int repeatedGradleCalls) {
  private static final Map<String, Budget> DEFAULTS =
      Map.of(
          "adopt", new Budget(150, 8),
          "fix-findings", new Budget(120, 12),
          "fix-cves", new Budget(150, 8),
          "upgrade", new Budget(80, 6),
          "conventions", new Budget(80, 6),
          "null-mark-packages", new Budget(150, 12));
  private static final Budget FALLBACK = new Budget(150, 10);

  /**
   * The budget of a skill's run on a fixture.
   *
   * @param repo the checkout, which has the fixture
   * @param skill the skill
   * @param fixture the fixture as the user named it
   * @return the skill's defaults, with what the fixture's {@code .eval/budget.json} sets
   * @throws IOException if that file isn't valid JSON
   */
  static Budget of(Repo repo, String skill, String fixture) throws IOException {
    Budget defaults = DEFAULTS.getOrDefault(skill, FALLBACK);
    Optional<Path> directory = repo.fixture(fixture);
    if (directory.isEmpty()) {
      return defaults;
    }
    Path file = directory.get().resolve(".eval").resolve("budget.json");
    if (!Files.isRegularFile(file)) {
      return defaults;
    }
    JsonNode override = Json.tree(Files.readString(file));
    return new Budget(
        override.path("turns").asInt(defaults.turns),
        override.path("repeatedGradleCalls").asInt(defaults.repeatedGradleCalls));
  }
}
