package dev.balakmran.sterling.evals.transcript;

import org.jspecify.annotations.Nullable;

/**
 * One tool call the agent made, with its outcome.
 *
 * @param tool the tool's name as the agent calls it, such as {@code Bash} or {@code Edit}
 * @param command what the call acts on: a shell command for {@code Bash}, a file path for the file
 *     tools, the skill's name for {@code Skill}; null when the call has none of these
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

  /**
   * Whether this call is a shell command, which is what the forbidden-command checks inspect.
   *
   * @return true for {@code Bash}, and for {@code PowerShell} and {@code shell}, as other agents
   *     name theirs
   */
  public boolean isShell() {
    return tool.equals("Bash") || tool.equals("PowerShell") || tool.equals("shell");
  }
}
