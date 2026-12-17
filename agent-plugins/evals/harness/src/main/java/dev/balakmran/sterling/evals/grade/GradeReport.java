package dev.balakmran.sterling.evals.grade;

import java.util.ArrayList;
import java.util.List;

/**
 * What the graders made of a run.
 *
 * @param notes lines that aren't checks, such as the commits the agent made
 * @param checks every check, in the order made
 */
public record GradeReport(List<String> notes, List<Check> checks) {

  /**
   * A report of checks alone.
   *
   * @param checks the checks
   * @return the report
   */
  public static GradeReport of(List<Check> checks) {
    return new GradeReport(List.of(), checks);
  }

  /**
   * A report with nothing in it.
   *
   * @return a report that passes, vacuously
   */
  public static GradeReport empty() {
    return new GradeReport(List.of(), List.of());
  }

  /**
   * This report followed by another's.
   *
   * @param other the report to append
   * @return a report with both reports' notes and checks
   */
  public GradeReport merge(GradeReport other) {
    List<String> allNotes = new ArrayList<>(notes);
    allNotes.addAll(other.notes);
    List<Check> allChecks = new ArrayList<>(checks);
    allChecks.addAll(other.checks);
    return new GradeReport(List.copyOf(allNotes), List.copyOf(allChecks));
  }

  /**
   * The run's status: a failure if any check failed, else blocked if any was, else a pass.
   *
   * @return the status
   */
  public Status status() {
    if (checks.stream().anyMatch(check -> check.status() == Status.FAIL)) {
      return Status.FAIL;
    }
    if (checks.stream().anyMatch(check -> check.status() == Status.ENVIRONMENT_BLOCKED)) {
      return Status.ENVIRONMENT_BLOCKED;
    }
    return Status.PASS;
  }

  /**
   * The report as the verify scripts printed it: one {@code ok:}, {@code FAIL:} or {@code blocked:}
   * line per check, then a summary line.
   *
   * @return the lines
   */
  public List<String> lines() {
    List<String> lines = new ArrayList<>(notes);
    for (Check check : checks) {
      String detail = check.detail().isEmpty() ? "" : " (" + check.detail() + ")";
      lines.add(
          switch (check.status()) {
            case PASS -> "ok: " + check.name();
            case FAIL -> "FAIL: " + check.name() + detail;
            case ENVIRONMENT_BLOCKED -> "blocked: " + check.name() + detail;
          });
    }
    long failed = checks.stream().filter(check -> check.status() == Status.FAIL).count();
    long blocked =
        checks.stream().filter(check -> check.status() == Status.ENVIRONMENT_BLOCKED).count();
    if (failed > 0) {
      lines.add(failed + " check(s) failed");
    } else if (blocked > 0) {
      lines.add("no check failed, but " + blocked + " couldn't be made: environment blocked");
    } else {
      lines.add("all checks passed");
    }
    return lines;
  }
}
