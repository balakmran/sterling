package dev.balakmran.sterling.evals.score;

import dev.balakmran.sterling.evals.grade.Status;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** Renders a scorecard as the Markdown a person reads. */
public final class SummaryMarkdown {
  private SummaryMarkdown() {}

  /**
   * Renders a scorecard.
   *
   * @param summary the scorecard
   * @return the lines of {@code summary.md}
   */
  public static List<String> render(Summary summary) {
    List<String> lines = new ArrayList<>();
    lines.add("# Eval results");
    lines.add("");
    lines.add(
        "Sterling %s, git %s, agent %s, model %s, %s"
            .formatted(
                summary.sterlingVersion(),
                summary.gitSha(),
                summary.agent(),
                summary.model() == null ? "default" : summary.model(),
                summary.createdAt()));
    lines.add("");
    lines.add(
        "| Run | Trials | pass@k | pass^k | Passed | Failed | Blocked | Turns (min/median/max) |"
            + " Wall time s (min/median/max) | Cost USD (min/median/max) |");
    lines.add("|---|---|---|---|---|---|---|---|---|---|");
    for (Summary.Run run : summary.runs()) {
      lines.add(
          "| %s | %d | %s | %s | %d | %d | %d | %s | %s | %s |"
              .formatted(
                  run.name(),
                  run.trials(),
                  yesNo(run.passAtK()),
                  yesNo(run.passAllK()),
                  run.passed(),
                  run.failed(),
                  run.environmentBlocked(),
                  stat(run.turns(), 1, 0),
                  stat(run.wallTimeMs(), 1000, 1),
                  run.costUsd() == null ? "unknown" : stat(run.costUsd(), 1, 2)));
    }
    for (Summary.Run run : summary.runs()) {
      lines.add("");
      lines.add("## " + run.name());
      lines.add("");
      lines.add("| Check | Passed | Rate | |");
      lines.add("|---|---|---|---|");
      for (Summary.CheckRate check : run.checks()) {
        lines.add(
            String.format(
                Locale.ROOT,
                "| %s | %d/%d | %.0f%% | %s |",
                check.name(),
                check.passed(),
                check.trials(),
                check.passRate() * 100,
                check.flaky() ? "flaky" : ""));
      }
    }
    blocked(summary, lines);
    return lines;
  }

  private static void blocked(Summary summary, List<String> lines) {
    List<String> blocked = new ArrayList<>();
    for (Summary.Run run : summary.runs()) {
      for (Summary.TrialSummary trial : run.trialResults()) {
        if (trial.status() == Status.ENVIRONMENT_BLOCKED) {
          blocked.add(
              "- %s, trial %d: %s"
                  .formatted(run.name(), trial.trial(), String.join(", ", trial.blockedChecks())));
        }
      }
    }
    if (!blocked.isEmpty()) {
      lines.add("");
      lines.add("## Environment blocked");
      lines.add("");
      lines.add(
          "These trials never count as passed; the environment kept a check from being made.");
      lines.add("");
      lines.addAll(blocked);
    }
  }

  private static String yesNo(boolean value) {
    return value ? "yes" : "no";
  }

  private static String stat(Summary.@Nullable Stat stat, double divisor, int decimals) {
    if (stat == null) {
      return "unknown";
    }
    String format = "%." + decimals + "f";
    return String.join(
        "/",
        String.format(Locale.ROOT, format, stat.min() / divisor),
        String.format(Locale.ROOT, format, stat.median() / divisor),
        String.format(Locale.ROOT, format, stat.max() / divisor));
  }
}
