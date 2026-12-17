package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Fails a run in which a call of one of the skill's own scripts was refused permission. A skill
 * lists the scripts it runs in {@code allowed-tools}, so with the permission audit on ({@code
 * --audit-permissions}, which withholds blanket {@code Bash}) none of them may be denied; that
 * would mean the skill's allowlist doesn't cover a command the skill tells the agent to run. Every
 * other refusal is listed in the report's notes.
 */
public final class PermissionAuditGrader extends TranscriptGrader {
  private static final Pattern SKILL_SCRIPT =
      Pattern.compile("(?<![\\w.])(Detect|Outcomes|Coverage|Scan)\\.java(?![\\w.])");

  /** Creates the grader. */
  public PermissionAuditGrader() {}

  @Override
  public String name() {
    return "permission-audit";
  }

  @Override
  protected GradeReport grade(GradeContext context, NormalizedTranscript transcript) {
    List<String> notes = new ArrayList<>();
    List<String> scripts = new ArrayList<>();
    for (ToolCall call : transcript.toolCalls()) {
      if (call.permissionDenied()) {
        @Nullable String command = call.command();
        notes.add("denied: " + (call.tool() + " " + (command == null ? "" : command)).strip());
        if (call.isShell() && command != null && SKILL_SCRIPT.matcher(command).find()) {
          scripts.add(command);
        }
      }
    }
    Check check =
        Check.of(
            "no call of a skill script was refused permission",
            scripts.isEmpty(),
            String.join("; ", scripts));
    return new GradeReport(List.copyOf(notes), List.of(check));
  }
}
