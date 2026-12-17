package dev.balakmran.sterling.evals.score;

import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.Status;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Adds the trials of a run up into its entry in a scorecard. */
public final class Summarizer {
  private Summarizer() {}

  /**
   * Adds up trials.
   *
   * <p>{@code passAtK} holds when any trial passed and {@code passAllK} when every one did. A trial
   * the environment blocked is neither a pass nor a failure: it keeps {@code passAllK} false, and
   * it is counted apart.
   *
   * @param name the run's name
   * @param skill the skill under test
   * @param fixture the fixture as the user named it
   * @param profile the profile the run set, or null
   * @param trials the trials, in order
   * @return the run's entry
   */
  public static Summary.Run summarize(
      String name,
      String skill,
      String fixture,
      @Nullable String profile,
      List<TrialResult> trials) {
    int passed = count(trials, Status.PASS);
    int failed = count(trials, Status.FAIL);
    int blocked = count(trials, Status.ENVIRONMENT_BLOCKED);
    List<Double> costs = new ArrayList<>();
    for (TrialResult trial : trials) {
      @Nullable Double cost = trial.costUsd();
      if (cost != null) {
        costs.add(cost);
      }
    }
    return new Summary.Run(
        name,
        skill,
        fixture,
        profile,
        trials.size(),
        passed > 0,
        !trials.isEmpty() && passed == trials.size(),
        passed,
        failed,
        blocked,
        checkRates(trials),
        stat(trials.stream().map(trial -> (double) trial.turns()).toList()),
        stat(trials.stream().map(trial -> (double) trial.wallTimeMs()).toList()),
        costs.isEmpty() ? null : stat(costs),
        trials.stream().map(Summarizer::summarize).toList());
  }

  private static Summary.TrialSummary summarize(TrialResult trial) {
    return new Summary.TrialSummary(
        trial.trial(),
        trial.status(),
        trial.turns(),
        trial.wallTimeMs(),
        trial.costUsd(),
        names(trial, Status.FAIL),
        names(trial, Status.ENVIRONMENT_BLOCKED),
        trial.directory());
  }

  private static List<String> names(TrialResult trial, Status status) {
    return trial.checks().stream()
        .filter(check -> check.status() == status)
        .map(Check::name)
        .toList();
  }

  private static int count(List<TrialResult> trials, Status status) {
    return (int) trials.stream().filter(trial -> trial.status() == status).count();
  }

  private static List<Summary.CheckRate> checkRates(List<TrialResult> trials) {
    Map<String, Map<Status, Integer>> counts = new LinkedHashMap<>();
    for (TrialResult trial : trials) {
      for (Check check : trial.checks()) {
        counts
            .computeIfAbsent(check.name(), key -> new EnumMap<>(Status.class))
            .merge(check.status(), 1, Integer::sum);
      }
    }
    List<Summary.CheckRate> rates = new ArrayList<>();
    counts.forEach((name, tally) -> {
      int passed = tally.getOrDefault(Status.PASS, 0);
      int failed = tally.getOrDefault(Status.FAIL, 0);
      int blocked = tally.getOrDefault(Status.ENVIRONMENT_BLOCKED, 0);
      int made = passed + failed + blocked;
      boolean flaky = passed > 0 && failed > 0;
      rates.add(
          new Summary.CheckRate(
              name, made, passed, failed, blocked, (double) passed / made, flaky));
    });
    return rates;
  }

  /**
   * The least, middle and greatest of some values.
   *
   * @param values the values; none gives zeros, as a run with no trials has no turns or time
   * @return the statistics
   */
  public static Summary.Stat stat(List<Double> values) {
    if (values.isEmpty()) {
      return new Summary.Stat(0, 0, 0);
    }
    List<Double> sorted = new ArrayList<>(values);
    Collections.sort(sorted);
    int size = sorted.size();
    double median =
        size % 2 == 1
            ? sorted.get(size / 2)
            : (sorted.get(size / 2 - 1) + sorted.get(size / 2)) / 2;
    return new Summary.Stat(sorted.get(0), median, sorted.get(size - 1));
  }
}
