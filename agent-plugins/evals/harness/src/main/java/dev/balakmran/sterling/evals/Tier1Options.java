package dev.balakmran.sterling.evals;

import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The options of {@code tier1}.
 *
 * @param agent the agent: {@code claude}, {@code copilot} or {@code codex}
 * @param probes the Tier 1 probes to run, in order
 * @param published whether to use the released plugin and skip the simulated release
 * @param version the Sterling version to simulate, or null for {@code version.txt}'s
 * @param model the model to ask the agent for, or null for its default
 * @param keep whether to keep every trial's work directory after a pass
 * @param trials how many trials to run per probe
 * @param out where scorecards go, or null for {@code build/eval-results}
 * @param auditPermissions whether to leave blanket shell permission off on Claude Code
 * @param repo the Sterling checkout, or null to search upward from the working directory
 */
public record Tier1Options(
    String agent,
    List<Tier1Probe> probes,
    boolean published,
    @Nullable String version,
    @Nullable String model,
    boolean keep,
    int trials,
    @Nullable Path out,
    boolean auditPermissions,
    @Nullable Path repo) {

  /** Validates that at least one probe is selected and copies the probe list defensively. */
  public Tier1Options {
    if (probes.isEmpty()) {
      throw new IllegalArgumentException("At least one probe is required.");
    }
    probes = List.copyOf(probes);
  }

  /**
   * These options with a model.
   *
   * @param name the model to ask the agent for
   * @return the copy
   */
  public Tier1Options withModel(String name) {
    return new Tier1Options(
        agent, probes, published, version, name, keep, trials, out, auditPermissions, repo);
  }
}
