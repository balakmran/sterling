package dev.balakmran.sterling.evals;

import java.util.List;

/**
 * The options of {@code routing}.
 *
 * @param common the options every command that runs an agent takes
 * @param cases the routing prompt cases to run, in order
 */
public record RoutingOptions(CommonOptions common, List<RoutingCase> cases) {

  /** Validates that at least one routing case is selected and copies the list defensively. */
  public RoutingOptions {
    if (cases.isEmpty()) {
      throw new IllegalArgumentException("At least one routing case is required.");
    }
    cases = List.copyOf(cases);
  }
}
