package dev.balakmran.sterling.evals;

import java.util.List;

/** The agent plugin's skills, which each have a prompt and a grader. */
public final class Skills {
  /** Every skill the evals cover. */
  public static final List<String> ALL =
      List.of("adopt", "fix-findings", "fix-cves", "upgrade", "conventions", "null-mark-packages");

  /** The skills whose runs may set a {@code sterling.profile}. */
  public static final List<String> PROFILED =
      List.of("fix-findings", "fix-cves", "null-mark-packages");

  private Skills() {}
}
