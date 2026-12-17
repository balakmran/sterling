package dev.balakmran.sterling.evals.transcript;

import java.util.List;

/**
 * What an agent did in one run, in the same shape for every agent, so graders never read a raw log.
 *
 * @param turns how many turns the agent took
 * @param toolCalls every tool call, in the order made
 * @param finalReport what the agent said last, which is prose and never the evidence of success
 * @param usage tokens and cost, as far as the agent reports them
 * @param wallTimeMs how long the run took, in milliseconds
 * @param exitCode the agent process's exit code
 */
public record NormalizedTranscript(
    int turns,
    List<ToolCall> toolCalls,
    String finalReport,
    Usage usage,
    long wallTimeMs,
    int exitCode) {

  /**
   * The transcript of a run that did nothing, such as one played by another harness.
   *
   * @return a transcript with no turns and no tool calls
   */
  public static NormalizedTranscript empty() {
    return new NormalizedTranscript(0, List.of(), "", Usage.UNKNOWN, 0, 0);
  }
}
