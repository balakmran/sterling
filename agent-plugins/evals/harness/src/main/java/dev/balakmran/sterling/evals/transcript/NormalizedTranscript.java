package dev.balakmran.sterling.evals.transcript;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What an agent did in one run, in the same shape for every agent, so graders never read a raw log.
 *
 * @param turns how many turns the agent took
 * @param toolCalls every tool call, in the order made
 * @param finalReport what the agent said last, which is prose and never the evidence of success
 * @param usage tokens and cost, as far as the agent reports them
 * @param wallTimeMs how long the run took, in milliseconds
 * @param exitCode the agent process's exit code
 * @param error fatal agent-level error reported by the CLI (such as quota exhaustion), or null when
 *     none
 */
public record NormalizedTranscript(
    int turns,
    List<ToolCall> toolCalls,
    String finalReport,
    Usage usage,
    long wallTimeMs,
    int exitCode,
    @Nullable String error) {

  /**
   * Creates a normalized transcript with no fatal agent-level error.
   *
   * @param turns how many turns the agent took
   * @param toolCalls every tool call, in the order made
   * @param finalReport what the agent said last
   * @param usage tokens and cost, as far as the agent reports them
   * @param wallTimeMs how long the run took, in milliseconds
   * @param exitCode the agent process's exit code
   */
  public NormalizedTranscript(
      int turns,
      List<ToolCall> toolCalls,
      String finalReport,
      Usage usage,
      long wallTimeMs,
      int exitCode) {
    this(turns, toolCalls, finalReport, usage, wallTimeMs, exitCode, null);
  }

  /**
   * Returns a copy of this transcript with the given fatal agent-level error.
   *
   * @param error the error message, or null to clear it
   * @return the updated transcript
   */
  public NormalizedTranscript withError(@Nullable String error) {
    return new NormalizedTranscript(
        turns, toolCalls, finalReport, usage, wallTimeMs, exitCode, error);
  }

  /**
   * The transcript of a run that did nothing, such as one played by another harness.
   *
   * @return a transcript with no turns and no tool calls
   */
  public static NormalizedTranscript empty() {
    return new NormalizedTranscript(0, List.of(), "", Usage.UNKNOWN, 0, 0, null);
  }
}
