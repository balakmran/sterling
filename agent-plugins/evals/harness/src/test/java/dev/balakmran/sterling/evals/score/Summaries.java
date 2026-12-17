package dev.balakmran.sterling.evals.score;

import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.Status;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Small scorecards for tests of what is added up and compared. */
final class Summaries {
  private Summaries() {}

  /** A trial with the given checks, whose status follows from them. */
  static TrialResult trial(
      int number, int turns, long wallTimeMs, @Nullable Double cost, Check... checks) {
    Status status = Status.PASS;
    for (Check check : checks) {
      if (check.status() == Status.FAIL) {
        status = Status.FAIL;
      } else if (check.status() == Status.ENVIRONMENT_BLOCKED && status == Status.PASS) {
        status = Status.ENVIRONMENT_BLOCKED;
      }
    }
    return new TrialResult(
        number, status, List.of(checks), turns, wallTimeMs, cost, "adopt-x/trial-" + number);
  }

  static TrialResult trial(int number, Check... checks) {
    return trial(number, 10, 60_000, 1.0, checks);
  }

  static Summary.Run run(String name, TrialResult... trials) {
    return Summarizer.summarize(name, "adopt", "x", null, List.of(trials));
  }

  static Summary summary(Summary.Run... runs) {
    return new Summary(
        Summary.SCHEMA_VERSION,
        "2026-12-16T10:11:12Z",
        "0.12.0",
        "abc1234",
        "claude",
        null,
        new ArrayList<>(List.of(runs)));
  }
}
