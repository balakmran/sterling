package dev.balakmran.sterling.evals;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * The options {@code run}, {@code tier1} and {@code routing} share.
 *
 * @param agent the agent: {@code claude}, {@code copilot} or {@code codex}
 * @param published whether to use the released plugin and skip the simulated release
 * @param version the Sterling version to simulate, or null for {@code version.txt}'s
 * @param model the model to ask the agent for, or null for its default
 * @param keep whether to keep every trial's work directory after a pass
 * @param trials how many times to run each job
 * @param out where scorecards go, or null for {@code build/eval-results}
 * @param auditPermissions whether to leave blanket shell permission off, so skills' own
 *     pre-approvals are exercised; always false for {@code routing}
 * @param repo the Sterling checkout, or null to search upward from the working directory
 */
public record CommonOptions(
    String agent,
    boolean published,
    @Nullable String version,
    @Nullable String model,
    boolean keep,
    int trials,
    @Nullable Path out,
    boolean auditPermissions,
    @Nullable Path repo) {

  /**
   * These options with a model.
   *
   * @param name the model to ask the agent for
   * @return the copy
   */
  public CommonOptions withModel(String name) {
    return new CommonOptions(
        agent, published, version, name, keep, trials, out, auditPermissions, repo);
  }
}
