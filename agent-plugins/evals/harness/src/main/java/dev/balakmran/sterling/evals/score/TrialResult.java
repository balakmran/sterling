package dev.balakmran.sterling.evals.score;

import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.Status;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What one trial of a run came to, as far as a scorecard needs it.
 *
 * @param trial the number of the trial, from 1
 * @param status the trial's status: a failure if any check failed, else blocked if any was
 * @param checks every check, in the order made
 * @param turns how many turns the agent took
 * @param wallTimeMs how long the agent ran, in milliseconds
 * @param costUsd what the agent's CLI said the run cost, or null when it doesn't say
 * @param directory where the trial's files are, relative to the scorecard's directory
 */
public record TrialResult(
    int trial,
    Status status,
    List<Check> checks,
    int turns,
    long wallTimeMs,
    @Nullable Double costUsd,
    String directory) {}
