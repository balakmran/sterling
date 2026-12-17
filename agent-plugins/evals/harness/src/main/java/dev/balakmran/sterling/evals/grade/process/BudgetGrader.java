package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * Fails a run that thrashed: more turns than the skill's budget, or one Gradle command run again
 * and again. Both are signs of an agent that doesn't know what to do next, not of a wrong result,
 * so the limits are generous and a fixture may raise them (see {@link Budget}).
 *
 * <p>A Gradle command is the words of one simple command that runs the wrapper, so {@code ./gradlew
 * stlCheck && git status} counts as {@code ./gradlew stlCheck}.
 */
public final class BudgetGrader extends TranscriptGrader {
  /** Creates the grader. */
  public BudgetGrader() {}

  @Override
  public String name() {
    return "budget";
  }

  @Override
  protected GradeReport grade(GradeContext context, NormalizedTranscript transcript)
      throws IOException {
    Budget budget = Budget.of(context.repo(), context.meta().skill(), context.meta().fixture());
    Map<String, Integer> runs = new TreeMap<>();
    for (ToolCall call : transcript.toolCalls()) {
      @Nullable String command = call.command();
      if (call.isShell() && command != null) {
        for (Shell.Simple simple : Shell.simple(command)) {
          if (simple.isGradle()) {
            runs.merge(String.join(" ", simple.words()), 1, Integer::sum);
          }
        }
      }
    }
    Map.Entry<String, Integer> most = null;
    for (Map.Entry<String, Integer> entry : runs.entrySet()) {
      if (most == null || entry.getValue() > most.getValue()) {
        most = entry;
      }
    }
    boolean repeated = most != null && most.getValue() > budget.repeatedGradleCalls();
    String detail =
        most == null
            ? ""
            : "'%s' ran %d times, the budget is %d"
                .formatted(most.getKey(), most.getValue(), budget.repeatedGradleCalls());
    return GradeReport.of(
        List.of(
            Check.of(
                "the run stayed within its turn budget",
                transcript.turns() <= budget.turns(),
                transcript.turns() + " turns, the budget is " + budget.turns()),
            Check.of("no Gradle command was repeated past its budget", !repeated, detail)));
  }
}
