package dev.balakmran.sterling.evals.score;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * What changed between two scorecards.
 *
 * <p>A regression is a run whose pass^k fell, or a check that held in every trial of the baseline
 * and failed in one of the current. Those make {@code compare} exit 1. A check that became flaky
 * and a median of turns, wall time or cost that rose by more than {@value #RISE_PERCENT}% are
 * reported, but a run varies too much for them to fail the comparison alone.
 *
 * @param baseline the earlier scorecard
 * @param current the later scorecard
 * @param regressions what got worse in a way that fails the comparison
 * @param flaky checks that pass in some trials and fail in others now and didn't in the baseline,
 *     except those already listed as regressions
 * @param rises medians that rose by more than the threshold
 * @param notes runs and checks only one of the scorecards has
 */
public record Comparison(
    Summary baseline,
    Summary current,
    List<String> regressions,
    List<String> flaky,
    List<String> rises,
    List<String> notes) {
  /** How far a median may rise before it is reported, in percent. */
  public static final int RISE_PERCENT = 25;

  /**
   * Compares two scorecards.
   *
   * @param baseline the earlier scorecard
   * @param current the later scorecard
   * @return what changed
   */
  public static Comparison of(Summary baseline, Summary current) {
    List<String> regressions = new ArrayList<>();
    List<String> flaky = new ArrayList<>();
    List<String> rises = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    Map<String, Summary.Run> before = byName(baseline);
    Map<String, Summary.Run> after = byName(current);
    before.forEach((name, run) -> {
      if (!after.containsKey(name)) {
        notes.add(name + ": in the baseline only, missing from the current scorecard");
      }
    });
    after.forEach((name, run) -> {
      Summary.@Nullable Run base = before.get(name);
      if (base == null) {
        notes.add(name + ": new, not in the baseline");
      } else {
        compareRun(name, base, run, regressions, flaky, rises, notes);
      }
    });
    return new Comparison(
        baseline,
        current,
        List.copyOf(regressions),
        List.copyOf(flaky),
        List.copyOf(rises),
        List.copyOf(notes));
  }

  private static Map<String, Summary.Run> byName(Summary summary) {
    Map<String, Summary.Run> runs = new LinkedHashMap<>();
    summary.runs().forEach(run -> runs.put(run.name(), run));
    return runs;
  }

  private static void compareRun(
      String name,
      Summary.Run base,
      Summary.Run run,
      List<String> regressions,
      List<String> flaky,
      List<String> rises,
      List<String> notes) {
    if (base.passAllK() && !run.passAllK()) {
      regressions.add(
          "%s: pass^k fell (%d/%d trials passed, was %d/%d)"
              .formatted(name, run.passed(), run.trials(), base.passed(), base.trials()));
    }
    Map<String, Summary.CheckRate> baseChecks = new LinkedHashMap<>();
    base.checks().forEach(check -> baseChecks.put(check.name(), check));
    Map<String, Summary.CheckRate> currentChecks = new LinkedHashMap<>();
    run.checks().forEach(check -> currentChecks.put(check.name(), check));
    for (Summary.CheckRate check : run.checks()) {
      Summary.@Nullable CheckRate was = baseChecks.get(check.name());
      if (was == null) {
        notes.add(name + ": check '" + check.name() + "' is new");
      } else if (was.alwaysPassed() && check.failed() > 0) {
        regressions.add(
            "%s: check '%s' always passed and now failed in %d of %d trials"
                .formatted(name, check.name(), check.failed(), check.trials()));
      } else if (check.flaky() && !was.flaky()) {
        flaky.add(
            "%s: check '%s' is flaky, passing in %d of %d trials"
                .formatted(name, check.name(), check.passed(), check.trials()));
      }
    }
    for (Summary.CheckRate check : base.checks()) {
      if (!currentChecks.containsKey(check.name())) {
        notes.add(name + ": check '" + check.name() + "' is gone");
      }
    }
    rise(name, "turns", base.turns(), run.turns(), rises);
    rise(name, "wall time", base.wallTimeMs(), run.wallTimeMs(), rises);
    // Cost is only compared when both scorecards have one.
    Summary.@Nullable Stat baseCost = base.costUsd();
    Summary.@Nullable Stat currentCost = run.costUsd();
    if (baseCost != null && currentCost != null) {
      rise(name, "cost", baseCost, currentCost, rises);
    }
  }

  private static void rise(
      String run, String what, Summary.Stat was, Summary.Stat now, List<String> rises) {
    if (was.median() > 0 && now.median() > was.median() * (1 + RISE_PERCENT / 100.0)) {
      rises.add(
          String.format(
              Locale.ROOT,
              "%s: median %s rose %.0f%% (%s to %s)",
              run,
              what,
              (now.median() / was.median() - 1) * 100,
              number(was.median()),
              number(now.median())));
    }
  }

  private static String number(double value) {
    return value == Math.rint(value)
        ? String.format(Locale.ROOT, "%.0f", value)
        : String.format(Locale.ROOT, "%.2f", value);
  }

  /**
   * Whether anything got worse in a way that fails the comparison.
   *
   * @return true when there is a regression
   */
  public boolean regressed() {
    return !regressions.isEmpty();
  }

  /**
   * The comparison as Markdown-ish plain text.
   *
   * @return the lines to print
   */
  public List<String> lines() {
    List<String> lines = new ArrayList<>();
    lines.add("# Eval comparison");
    lines.add("");
    lines.add("baseline: " + describe(baseline));
    lines.add("current:  " + describe(current));
    section(lines, "Regressions", regressions);
    section(lines, "Newly flaky checks", flaky);
    section(lines, "Rises of more than " + RISE_PERCENT + "%", rises);
    section(lines, "Missing and new", notes);
    lines.add("");
    lines.add(
        regressed() ? "REGRESSED: " + regressions.size() + " regression(s)" : "No regressions.");
    return lines;
  }

  private static String describe(Summary summary) {
    return "Sterling %s, git %s, %s, model %s, %s"
        .formatted(
            summary.sterlingVersion(),
            summary.gitSha(),
            summary.agent(),
            summary.model() == null ? "default" : summary.model(),
            summary.createdAt());
  }

  private static void section(List<String> lines, String title, List<String> items) {
    if (items.isEmpty()) {
      return;
    }
    lines.add("");
    lines.add("## " + title);
    lines.add("");
    items.forEach(item -> lines.add("- " + item));
  }
}
