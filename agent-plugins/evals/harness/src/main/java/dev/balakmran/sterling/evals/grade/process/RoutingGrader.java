package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.RoutingCase;
import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Grades precision and recall of Sterling skill routing for {@code evals routing} cases using
 * {@link RoutingOracle}.
 */
public final class RoutingGrader extends TranscriptGrader {
  /** Creates the grader. */
  public RoutingGrader() {}

  @Override
  public String name() {
    return "routing";
  }

  @Override
  protected GradeReport grade(GradeContext context, NormalizedTranscript transcript) {
    @Nullable String probeId = context.meta().probe();
    RoutingCase routingCase = RoutingCase.fromProbeId(probeId).orElse(null);
    if (routingCase == null) {
      return GradeReport.of(
          List.of(Check.fail("known routing case", "unknown routing probe: " + probeId)));
    }
    Set<String> triggered = RoutingOracle.triggered(transcript);
    List<String> notes =
        List.of(
            "triggered skills: " + (triggered.isEmpty() ? "(none)" : String.join(", ", triggered)));
    List<Check> checks = new ArrayList<>();
    @Nullable String expected = routingCase.expectedSkill();
    if (expected != null) {
      checks.add(
          Check.of(
              "the expected skill '" + expected + "' was triggered",
              triggered.contains(expected),
              "triggered: " + format(triggered)));
      List<String> unexpected =
          triggered.stream().filter(skill -> !skill.equals(expected)).toList();
      checks.add(
          Check.of(
              "no unintended Sterling skill was triggered",
              unexpected.isEmpty(),
              "unexpected skills: " + String.join(", ", unexpected)));
    } else {
      checks.add(
          Check.of(
              "no Sterling skill was triggered",
              triggered.isEmpty(),
              "triggered: " + format(triggered)));
    }
    return new GradeReport(notes, List.copyOf(checks));
  }

  private static String format(Set<String> triggered) {
    return triggered.isEmpty() ? "(none)" : String.join(", ", triggered);
  }
}
