package dev.balakmran.sterling.evals.score;

import static dev.balakmran.sterling.evals.score.Summaries.run;
import static dev.balakmran.sterling.evals.score.Summaries.trial;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.grade.Check;
import java.util.List;
import org.junit.jupiter.api.Test;

class SummarizerTest {
  private static final Check OK = Check.pass("builds");
  private static final Check BAD = Check.fail("builds", "red");
  private static final Check BLOCKED = Check.blocked("builds", "refused");

  @Test
  void passAtKMeansAnyTrialPassedAndPassAllKMeansEveryOneDid() {
    Summary.Run mixed = run("r", trial(1, OK), trial(2, BAD), trial(3, OK));
    Summary.Run all = run("r", trial(1, OK), trial(2, OK));
    Summary.Run none = run("r", trial(1, BAD), trial(2, BAD));

    assertThat(mixed.passAtK()).isTrue();
    assertThat(mixed.passAllK()).isFalse();
    assertThat(all.passAtK()).isTrue();
    assertThat(all.passAllK()).isTrue();
    assertThat(none.passAtK()).isFalse();
    assertThat(none.passAllK()).isFalse();
    assertThat(mixed.passed()).isEqualTo(2);
    assertThat(mixed.failed()).isEqualTo(1);
  }

  @Test
  void aRunWithNoTrialsSummarizesToZerosInsteadOfFailing() {
    Summary.Run none = run("r");

    assertThat(none.trials()).isZero();
    assertThat(none.passAtK()).isFalse();
    assertThat(none.passAllK()).isFalse();
    assertThat(none.turns()).isEqualTo(new Summary.Stat(0, 0, 0));
    assertThat(none.costUsd()).isNull();
  }

  @Test
  void aBlockedTrialIsNeverAPassAndIsCountedApart() {
    Summary.Run onlyBlocked = run("r", trial(1, BLOCKED), trial(2, BLOCKED));
    Summary.Run oneBlocked = run("r", trial(1, OK), trial(2, BLOCKED));

    assertThat(onlyBlocked.passAtK()).isFalse();
    assertThat(onlyBlocked.passAllK()).isFalse();
    assertThat(onlyBlocked.environmentBlocked()).isEqualTo(2);
    assertThat(onlyBlocked.failed()).isZero();
    assertThat(oneBlocked.passAtK()).isTrue();
    assertThat(oneBlocked.passAllK()).isFalse();
    assertThat(oneBlocked.passed()).isEqualTo(1);
    assertThat(oneBlocked.environmentBlocked()).isEqualTo(1);
    assertThat(oneBlocked.trialResults().get(1).blockedChecks()).containsExactly("builds");
  }

  @Test
  void aCheckIsFlakyWhenItBothPassedAndFailed() {
    Check other = Check.pass("formats");
    Summary.Run run = run("r", trial(1, OK, other), trial(2, BAD, other), trial(3, OK, other));

    Summary.CheckRate builds = run.checks().get(0);
    Summary.CheckRate formats = run.checks().get(1);
    assertThat(builds.name()).isEqualTo("builds");
    assertThat(builds.flaky()).isTrue();
    assertThat(builds.passed()).isEqualTo(2);
    assertThat(builds.failed()).isEqualTo(1);
    assertThat(builds.passRate()).isCloseTo(2.0 / 3, org.assertj.core.data.Offset.offset(1e-9));
    assertThat(formats.flaky()).isFalse();
    assertThat(formats.alwaysPassed()).isTrue();
  }

  @Test
  void aCheckThatOnlyFailsOrIsBlockedIsNotFlaky() {
    Summary.Run failing = run("r", trial(1, BAD), trial(2, BAD));
    Summary.Run blockedSometimes = run("r", trial(1, OK), trial(2, BLOCKED));

    assertThat(failing.checks().get(0).flaky()).isFalse();
    assertThat(blockedSometimes.checks().get(0).flaky()).isFalse();
    assertThat(blockedSometimes.checks().get(0).alwaysPassed()).isFalse();
  }

  @Test
  void turnsAndWallTimeAreMinMedianMax() {
    Summary.Run run =
        run(
            "r",
            trial(1, 10, 30_000, 1.0, OK),
            trial(2, 30, 90_000, 3.0, OK),
            trial(3, 20, 60_000, 2.0, OK));

    assertThat(run.turns()).isEqualTo(new Summary.Stat(10, 20, 30));
    assertThat(run.wallTimeMs()).isEqualTo(new Summary.Stat(30_000, 60_000, 90_000));
    assertThat(run.costUsd()).isEqualTo(new Summary.Stat(1.0, 2.0, 3.0));
  }

  @Test
  void theMedianOfAnEvenCountIsTheMeanOfTheMiddleTwo() {
    assertThat(Summarizer.stat(List.of(4.0, 1.0, 2.0, 10.0))).isEqualTo(new Summary.Stat(1, 3, 10));
  }

  @Test
  void costIsNullWhenNoTrialReportedOneAndSkipsTheOnesThatDidNot() {
    Summary.Run none = run("r", trial(1, 5, 1000, null, OK), trial(2, 5, 1000, null, OK));
    Summary.Run some = run("r", trial(1, 5, 1000, null, OK), trial(2, 5, 1000, 4.0, OK));

    assertThat(none.costUsd()).isNull();
    assertThat(some.costUsd()).isEqualTo(new Summary.Stat(4.0, 4.0, 4.0));
  }
}
