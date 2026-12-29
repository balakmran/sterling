package dev.balakmran.sterling.evals.transcript;

import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * One tool call the agent made, with its outcome.
 *
 * @param tool the tool's name as the agent calls it, such as {@code Bash} or {@code Edit} for
 *     Claude Code, {@code bash} or {@code apply_patch} for Copilot CLI, {@code command_execution}
 *     or {@code file_change} for Codex CLI
 * @param command what the call acts on: a shell command for a shell tool, a file path for the file
 *     tools (the paths of a patch, one to a line), the skill's name for a skill tool; null when the
 *     call has none of these
 * @param input the call's arguments as the agent sent them, a JSON object
 * @param exitCode the shell command's exit code, or null when the call isn't a shell command or its
 *     result didn't say
 * @param isError whether the tool reported an error
 * @param permissionDenied whether the agent was refused permission to make the call
 * @param output the start of what the tool answered, which is how a refusal's own words reach a
 *     grader; empty when it answered nothing
 */
public record ToolCall(
    String tool,
    @Nullable String command,
    String input,
    @Nullable Integer exitCode,
    boolean isError,
    boolean permissionDenied,
    String output) {
  /** The most characters of {@code output} a call keeps. */
  public static final int OUTPUT_LIMIT = 2000;

  private static final Set<String> SHELLS =
      Set.of("bash", "powershell", "shell", "command_execution");
  private static final Set<String> FILE_WRITES =
      Set.of("write", "edit", "multiedit", "notebookedit", "apply_patch", "file_change", "create");

  /**
   * Whether this call is a shell command, which is what the forbidden-command checks inspect.
   *
   * @return true for a shell tool of any of the agents: {@code Bash} and {@code PowerShell}, their
   *     lowercase names in Copilot CLI, and Codex CLI's {@code command_execution}
   */
  public boolean isShell() {
    return SHELLS.contains(tool.toLowerCase(Locale.ROOT));
  }

  /**
   * Whether this call changes files through a file tool, not a shell command.
   *
   * @return true for the file tools of any of the agents, such as Claude Code's {@code Write} and
   *     {@code Edit}, Copilot CLI's {@code apply_patch} and Codex CLI's {@code file_change}
   */
  public boolean isFileWrite() {
    return FILE_WRITES.contains(tool.toLowerCase(Locale.ROOT));
  }
}
