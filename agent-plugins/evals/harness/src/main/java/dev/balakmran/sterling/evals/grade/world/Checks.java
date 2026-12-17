package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeReport;
import java.util.ArrayList;
import java.util.List;

/** The checks and notes a grader has made so far, in the order made. */
final class Checks {
  private final List<String> notes = new ArrayList<>();
  private final List<Check> checks = new ArrayList<>();

  /** A line that isn't a check, such as the commits the agent made. */
  void note(String note) {
    notes.add(note);
  }

  void pass(String name) {
    checks.add(Check.pass(name));
  }

  void fail(String name, String detail) {
    checks.add(Check.fail(name, detail));
  }

  /** A check that holds when a condition does. */
  void check(String name, boolean condition, String detail) {
    checks.add(Check.of(name, condition, detail));
  }

  /** A check that holds when a condition does, with nothing to say when it doesn't. */
  void check(String name, boolean condition) {
    check(name, condition, "");
  }

  void add(Check check) {
    checks.add(check);
  }

  GradeReport report() {
    return new GradeReport(List.copyOf(notes), List.copyOf(checks));
  }
}
