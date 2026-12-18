package dev.balakmran.sterling.evals;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** A parsed command line. */
public sealed interface Command {

  /**
   * {@code run}: set up a project, run an agent on it and grade the result.
   *
   * @param options what to run and how
   */
  record Run(RunOptions options) implements Command {}

  /**
   * {@code tier1}: run Tier 1 guardrail and adversarial micro-eval probes.
   *
   * @param options what to run and how
   */
  record Tier1(Tier1Options options) implements Command {}

  /**
   * {@code routing}: run positive and negative skill-routing prompt cases.
   *
   * @param options what to run and how
   */
  record Routing(RoutingOptions options) implements Command {}

  /**
   * {@code verify}: grade the project of a work directory a run kept.
   *
   * @param work the work directory
   * @param repo a {@code --repo} directory, or null to search
   */
  record Verify(Path work, @Nullable Path repo) implements Command {}

  /**
   * {@code compare}: set two scorecards side by side.
   *
   * @param baseline the earlier {@code summary.json}
   * @param current the later {@code summary.json}
   */
  record Compare(Path baseline, Path current) implements Command {}

  /** {@code --help}: print the usage. */
  record Help() implements Command {}
}
