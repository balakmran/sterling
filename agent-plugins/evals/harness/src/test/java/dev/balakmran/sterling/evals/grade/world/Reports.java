package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Status;
import java.util.List;

/** What the tests ask of a grade report. */
public final class Reports {
  private Reports() {}

  /** The names of the checks that failed. */
  public static List<String> failed(GradeReport report) {
    return report.checks().stream()
        .filter(check -> check.status() == Status.FAIL)
        .map(Check::name)
        .toList();
  }

  /** The names of every check made. */
  public static List<String> names(GradeReport report) {
    return report.checks().stream().map(Check::name).toList();
  }

  /** A check by name; the report must have it. */
  public static Check check(GradeReport report, String name) {
    return report.checks().stream()
        .filter(check -> check.name().equals(name))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no check '" + name + "' in " + names(report)));
  }

  /** The report as the lines a user reads, for an assertion's description. */
  public static String text(GradeReport report) {
    return String.join("\n", report.lines());
  }
}
