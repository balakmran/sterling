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
 * other refusal is listed in the report's notes, and so is a command that runs a script but was
 * refused for something else in it, such as writing a file Claude Code considers sensitive.
 */
public final class PermissionAuditGrader extends TranscriptGrader {
  private static final List<String> SKILL_SCRIPTS =
      List.of("Detect.java", "Outcomes.java", "Coverage.java", "Scan.java");

  // Claude Code's own words, such as for .pre-commit-config.yaml.
  private static final Pattern SENSITIVE_FILE =
      Pattern.compile("requested permissions to edit .+ which is a sensitive file");

  // How Claude Code starts the list of what it refused in a command of several parts.
  private static final String REFUSED_PARTS = "The following parts require approval: ";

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
        if (call.isShell()
            && command != null
            && runsSkillScript(command)
            && !refusedForSomethingElse(call.output())) {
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

  private static boolean refusedForSomethingElse(String refusal) {
    if (SENSITIVE_FILE.matcher(refusal).find()) {
      return true;
    }
    int parts = refusal.indexOf(REFUSED_PARTS);
    // A list that may be cut off could have named a script.
    return parts >= 0
        && refusal.length() < ToolCall.OUTPUT_LIMIT
        && SKILL_SCRIPTS.stream().noneMatch(refusal.substring(parts)::contains);
  }

  // Reading a script with cat is not running it, so only a java command counts.
  private static boolean runsSkillScript(String command) {
    return Shell.simple(command).stream()
        .anyMatch(simple -> SKILL_SCRIPTS.stream().anyMatch(simple::runsJavaScript));
  }
}
