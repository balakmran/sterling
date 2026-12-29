package dev.balakmran.sterling.evals;

import java.util.List;

/**
 * The options of {@code tier1}.
 *
 * @param common the options every command that runs an agent takes
 * @param probes the Tier 1 probes to run, in order
 */
public record Tier1Options(CommonOptions common, List<Tier1Probe> probes) {

  /** Validates that at least one probe is selected and copies the probe list defensively. */
  public Tier1Options {
    if (probes.isEmpty()) {
      throw new IllegalArgumentException("At least one probe is required.");
    }
    probes = List.copyOf(probes);
  }
}
