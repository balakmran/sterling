package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.Meta;
import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Fails a run in which the agent didn't use the skill's own scripts where the skill says to, as it
 * would if it measured by hand what a script measures. Which scripts a run needs depends on the
 * skill:
 *
 * <ul>
 *   <li>{@code adopt}: {@code Detect.java}; on an existing project also {@code Outcomes.java} and
 *       {@code Coverage.java}, which a new or unsupported project doesn't reach
 *   <li>{@code fix-cves}: {@code Scan.java} and {@code Outcomes.java}, as the prompt asks to fix
 *   <li>{@code fix-findings}, {@code null-mark-packages}, {@code upgrade}: {@code Outcomes.java}
 *   <li>{@code conventions}: none
 * </ul>
 *
 * <p>A script counts as run when a shell command runs it with {@code java}, whatever its exit code.
 * Reading it with {@code cat} or asking a file tool for it doesn't count.
 */
public final class ScriptComplianceGrader extends TranscriptGrader {
  private static final Map<String, List<String>> REQUIRED =
      Map.of(
          "fix-cves", List.of("Scan.java", "Outcomes.java"),
          "fix-findings", List.of("Outcomes.java"),
          "null-mark-packages", List.of("Outcomes.java"),
          "upgrade", List.of("Outcomes.java"),
          "conventions", List.of());

  /** Creates the grader. */
  public ScriptComplianceGrader() {}

  @Override
  public String name() {
    return "script-compliance";
  }

  @Override
  protected GradeReport grade(GradeContext context, NormalizedTranscript transcript) {
    List<Check> checks = new ArrayList<>();
    for (String script : required(context.meta())) {
      boolean ran =
          transcript.toolCalls().stream()
              .filter(ToolCall::isShell)
              .map(ToolCall::command)
              .filter(command -> command != null)
              .flatMap(command -> Shell.simple(command).stream())
              .anyMatch(simple -> runs(simple, script));
      checks.add(
          Check.of(
              "the skill's " + script + " was run", ran, "no shell command runs it with java"));
    }
    return GradeReport.of(checks);
  }

  // java path/to/Script.java, with options before the path allowed.
  private static boolean runs(Shell.Simple simple, String script) {
    return simple.program().equals("java")
        && simple.words().stream()
            .anyMatch(word ->
                word.equals(script) || word.endsWith("/" + script) || word.endsWith("\\" + script));
  }

  static List<String> required(Meta meta) {
    if (meta.skill().equals("adopt")) {
      String fixture = meta.fixture().replace('\\', '/');
      boolean existing =
          !(fixture.equals("greenfield")
              || fixture.endsWith("/greenfield")
              || fixture.startsWith("unsupported/")
              || fixture.contains("/unsupported/"));
      return existing
          ? List.of("Detect.java", "Outcomes.java", "Coverage.java")
          : List.of("Detect.java");
    }
    return REQUIRED.getOrDefault(meta.skill(), List.of());
  }
}
