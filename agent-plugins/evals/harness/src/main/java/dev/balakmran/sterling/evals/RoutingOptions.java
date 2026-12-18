package dev.balakmran.sterling.evals;

import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The options of {@code routing}.
 *
 * @param agent the agent: {@code claude}, {@code copilot} or {@code codex}
 * @param cases the routing prompt cases to run, in order
 * @param published whether to use the released plugin and skip the simulated release
 * @param version the Sterling version to simulate, or null for {@code version.txt}'s
 * @param model the model to ask the agent for, or null for its default
 * @param keep whether to keep every trial's work directory after a pass
 * @param trials how many trials to run per case
 * @param out where scorecards go, or null for {@code build/eval-results}
 * @param repo the Sterling checkout, or null to search upward from the working directory
 */
public record RoutingOptions(
    String agent,
    List<RoutingCase> cases,
    boolean published,
    @Nullable String version,
    @Nullable String model,
    boolean keep,
    int trials,
    @Nullable Path out,
    @Nullable Path repo) {

  /** Validates that at least one routing case is selected and copies the list defensively. */
  public RoutingOptions {
    if (cases.isEmpty()) {
      throw new IllegalArgumentException("At least one routing case is required.");
    }
    cases = List.copyOf(cases);
  }

  /**
   * These options with a model.
   *
   * @param name the model to ask the agent for
   * @return the copy
   */
  public RoutingOptions withModel(String name) {
    return new RoutingOptions(agent, cases, published, version, name, keep, trials, out, repo);
  }
}
