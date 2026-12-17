package dev.balakmran.sterling.evals.grade;

/**
 * One thing a grader looked at.
 *
 * @param name what was checked, in words that read after "ok:" or "FAIL:"; the same name every run,
 *     so scorecards can follow a check from run to run
 * @param status whether it held
 * @param detail why it didn't, or a note; empty when there is nothing to add
 */
public record Check(String name, Status status, String detail) {

  /**
   * A check that held.
   *
   * @param name what was checked
   * @return the check
   */
  public static Check pass(String name) {
    return new Check(name, Status.PASS, "");
  }

  /**
   * A check that didn't hold.
   *
   * @param name what was checked
   * @param detail what was found instead
   * @return the check
   */
  public static Check fail(String name, String detail) {
    return new Check(name, Status.FAIL, detail);
  }

  /**
   * A check the environment kept from being made.
   *
   * @param name what was checked
   * @param detail what got in the way
   * @return the check
   */
  public static Check blocked(String name, String detail) {
    return new Check(name, Status.ENVIRONMENT_BLOCKED, detail);
  }

  /**
   * A check that holds when a condition does.
   *
   * @param name what was checked
   * @param condition whether it held
   * @param detail what to say when it didn't
   * @return a pass or a failure
   */
  public static Check of(String name, boolean condition, String detail) {
    return condition ? pass(name) : fail(name, detail);
  }
}
