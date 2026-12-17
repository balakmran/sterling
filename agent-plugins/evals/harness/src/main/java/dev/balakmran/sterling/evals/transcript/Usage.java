package dev.balakmran.sterling.evals.transcript;

import org.jspecify.annotations.Nullable;

/**
 * What a run used, as far as the agent's CLI says. Each field is null when the CLI doesn't report
 * it.
 *
 * @param inputTokens every input token processed, including those read from or written to the
 *     prompt cache
 * @param outputTokens the tokens the model wrote
 * @param costUsd the cost in US dollars
 */
public record Usage(
    @Nullable Long inputTokens, @Nullable Long outputTokens, @Nullable Double costUsd) {

  /** A usage with nothing reported. */
  public static final Usage UNKNOWN = new Usage(null, null, null);
}
