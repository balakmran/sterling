package dev.balakmran.sterling.evals;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * The options of {@code run}.
 *
 * @param agent the agent: {@code claude}, {@code copilot} or {@code codex}
 * @param skill the skill under test
 * @param fixture a name under {@code fixtures/}, or the path of any project directory
 * @param style the {@code format.style} the prompt asks {@code adopt} for
 * @param profile {@code sterling.profile} to set in the project, or null for the fixture's own
 * @param published whether to use the released plugin and skip the simulated release
 * @param version the Sterling version to simulate, or null for {@code version.txt}'s
 * @param model the model to ask the agent for, or null for its default
 * @param keep whether to keep the work directory after a pass
 * @param prepareOnly whether to stop after setting up, for another harness to play the agent
 * @param trials how many times to run
 * @param out where scorecards go, or null for {@code build/eval-results}
 * @param auditPermissions whether to leave blanket shell permission off, so skills' own
 *     pre-approvals are exercised
 * @param repo the Sterling checkout, or null to search upward from the working directory
 */
public record RunOptions(
    String agent,
    String skill,
    String fixture,
    String style,
    @Nullable String profile,
    boolean published,
    @Nullable String version,
    @Nullable String model,
    boolean keep,
    boolean prepareOnly,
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
  public RunOptions withModel(String name) {
    return new RunOptions(
        agent,
        skill,
        fixture,
        style,
        profile,
        published,
        version,
        name,
        keep,
        prepareOnly,
        trials,
        out,
        auditPermissions,
        repo);
  }
}
