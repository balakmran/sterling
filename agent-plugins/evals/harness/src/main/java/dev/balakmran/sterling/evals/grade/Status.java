package dev.balakmran.sterling.evals.grade;

/** The outcome of a check, or of a whole run. */
public enum Status {
  /** The check held. */
  PASS,
  /** The check didn't hold: the skill or the agent got something wrong. */
  FAIL,
  /**
   * The check couldn't be made because the environment got in the way, such as an agent refusing to
   * write a file it considers sensitive. It never counts as a pass.
   */
  ENVIRONMENT_BLOCKED
}
