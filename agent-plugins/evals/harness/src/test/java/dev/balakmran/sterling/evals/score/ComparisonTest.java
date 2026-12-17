package dev.balakmran.sterling.evals.score;

import static dev.balakmran.sterling.evals.score.Summaries.run;
import static dev.balakmran.sterling.evals.score.Summaries.summary;
import static dev.balakmran.sterling.evals.score.Summaries.trial;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.grade.Check;
import org.junit.jupiter.api.Test;

class ComparisonTest {
  private static final Check A = Check.pass("a");
  private static final Check B = Check.pass("b");
  private static final Check A_BAD = Check.fail("a", "wrong");

  private static Summary.Run steady(String name) {
    return run(name, trial(1, A, B), trial(2, A, B));
  }

  @Test
  void identicalScorecardsHaveNothingToReport() {
    Comparison comparison = Comparison.of(summary(steady("r")), summary(steady("r")));

    assertThat(comparison.regressed()).isFalse();
    assertThat(comparison.regressions()).isEmpty();
    assertThat(comparison.flaky()).isEmpty();
    assertThat(comparison.rises()).isEmpty();
    assertThat(comparison.notes()).isEmpty();
    assertThat(comparison.lines()).contains("No regressions.");
  }

  @Test
  void aFallingPassAllKAndAnAlwaysPassingCheckThatFailsAreRegressions() {
    Summary.Run worse = run("r", trial(1, A, B), trial(2, A_BAD, B));

    Comparison comparison = Comparison.of(summary(steady("r")), summary(worse));

    assertThat(comparison.regressed()).isTrue();
    assertThat(comparison.regressions())
        .containsExactly(
            "r: pass^k fell (1/2 trials passed, was 2/2)",
            "r: check 'a' always passed and now failed in 1 of 2 trials");
    assertThat(comparison.flaky()).as("already a regression").isEmpty();
    assertThat(String.join("\n", comparison.lines()))
        .contains("## Regressions")
        .contains("REGRESSED");
  }

  @Test
  void aCheckThatWasAlreadyFailingDoesNotRegressWhenItStaysBroken() {
    Summary.Run before = run("r", trial(1, A_BAD, B), trial(2, A_BAD, B));
    Summary.Run after = run("r", trial(1, A_BAD, B), trial(2, A_BAD, B));

    assertThat(Comparison.of(summary(before), summary(after)).regressed()).isFalse();
  }

  @Test
  void aCheckThatBecameFlakyIsReportedWithoutFailingTheComparison() {
    Summary.Run before = run("r", trial(1, A_BAD, B), trial(2, A_BAD, B));
    Summary.Run after = run("r", trial(1, A, B), trial(2, A_BAD, B));

    Comparison comparison = Comparison.of(summary(before), summary(after));

    assertThat(comparison.flaky())
        .containsExactly("r: check 'a' is flaky, passing in 1 of 2 trials");
    assertThat(comparison.regressed()).isFalse();
  }

  @Test
  void aCheckThatWasFlakyBeforeIsNotNewlyFlaky() {
    Summary.Run flaky = run("r", trial(1, A, B), trial(2, A_BAD, B));

    assertThat(Comparison.of(summary(flaky), summary(flaky)).flaky()).isEmpty();
  }

  @Test
  void medianRisesOverAQuarterAreReported() {
    Summary.Run before = run("r", trial(1, 10, 60_000, 1.0, A), trial(2, 10, 60_000, 1.0, A));
    Summary.Run after = run("r", trial(1, 13, 70_000, 1.3, A), trial(2, 13, 70_000, 1.3, A));

    Comparison comparison = Comparison.of(summary(before), summary(after));

    assertThat(comparison.rises())
        .containsExactly(
            "r: median turns rose 30% (10 to 13)", "r: median cost rose 30% (1 to 1.30)");
    assertThat(comparison.regressed()).isFalse();
  }

  @Test
  void aRiseOfExactlyAQuarterIsNotReported() {
    Summary.Run before = run("r", trial(1, 20, 60_000, 1.0, A));
    Summary.Run after = run("r", trial(1, 25, 75_000, 1.25, A));

    assertThat(Comparison.of(summary(before), summary(after)).rises()).isEmpty();
  }

  @Test
  void costIsSkippedWhenEitherScorecardHasNone() {
    Summary.Run withCost = run("r", trial(1, 10, 60_000, 1.0, A));
    Summary.Run without = run("r", trial(1, 10, 60_000, null, A));
    Summary.Run dearer = run("r", trial(1, 10, 60_000, 9.0, A));

    assertThat(Comparison.of(summary(withCost), summary(without)).rises()).isEmpty();
    assertThat(Comparison.of(summary(without), summary(dearer)).rises()).isEmpty();
  }

  @Test
  void runsAndChecksOnlyOneSideHasAreReportedAsMissingOrNew() {
    Summary.Run before = run("old", trial(1, A, B));
    Summary.Run shared = run("r", trial(1, A, B));
    Summary.Run after = run("r", trial(1, A, Check.pass("c")));
    Summary.Run added = run("new", trial(1, A));

    Comparison comparison = Comparison.of(summary(before, shared), summary(after, added));

    assertThat(comparison.notes())
        .containsExactly(
            "old: in the baseline only, missing from the current scorecard",
            "r: check 'c' is new",
            "r: check 'b' is gone",
            "new: new, not in the baseline");
    assertThat(comparison.regressed()).isFalse();
  }
}
