package dev.balakmran.sterling.evals.score;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.UsageException;
import dev.balakmran.sterling.evals.grade.Status;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A scorecard: the {@code summary.json} of one invocation of {@code run}, read by {@code compare}.
 *
 * <p>Every field is stable within a {@link #SCHEMA_VERSION}; a reader that finds another version
 * must not guess.
 *
 * @param schemaVersion the shape of this file, 1
 * @param createdAt when the scorecard was written, an ISO-8601 instant
 * @param sterlingVersion the Sterling version the skills applied
 * @param gitSha the short commit of the Sterling checkout the harness ran from, or {@code nogit}
 * @param agent the agent that ran
 * @param model the model it was asked to use, or null for its default
 * @param runs one entry per skill, fixture and profile
 */
public record Summary(
    int schemaVersion,
    String createdAt,
    String sterlingVersion,
    String gitSha,
    String agent,
    @Nullable String model,
    List<Run> runs) {
  /** The version of the shape of {@code summary.json}. */
  public static final int SCHEMA_VERSION = 1;

  /**
   * Reads a {@code summary.json}.
   *
   * @param file the file
   * @return the scorecard
   * @throws IOException if the file can't be read or isn't a scorecard
   * @throws UsageException if it was written in a shape this version doesn't know
   */
  public static Summary read(Path file) throws IOException {
    Summary summary = Json.read(file, Summary.class);
    if (summary.schemaVersion() != SCHEMA_VERSION) {
      throw new UsageException(
          file
              + " has schemaVersion "
              + summary.schemaVersion()
              + "; this reads "
              + SCHEMA_VERSION);
    }
    return summary;
  }

  /**
   * The trials of one skill on one fixture, added up.
   *
   * @param name the run's directory name, {@code <skill>-<fixture>[-<profile>]}, which pairs runs
   *     across scorecards
   * @param skill the skill under test
   * @param fixture the fixture as the user named it
   * @param profile the {@code sterling.profile} the run set, or null for the fixture's own
   * @param trials how many trials ran
   * @param passAtK whether any trial passed
   * @param passAllK whether every trial passed; blocked trials never count as passed
   * @param passed how many trials passed
   * @param failed how many trials failed
   * @param environmentBlocked how many trials only the environment kept from passing
   * @param checks each check across the trials, in the order first seen
   * @param turns the agent's turns per trial
   * @param wallTimeMs the agent's wall time per trial, in milliseconds
   * @param costUsd the cost per trial in US dollars, or null when no trial reported one
   * @param trialResults each trial
   */
  public record Run(
      String name,
      String skill,
      String fixture,
      @Nullable String profile,
      int trials,
      boolean passAtK,
      boolean passAllK,
      int passed,
      int failed,
      int environmentBlocked,
      List<CheckRate> checks,
      Stat turns,
      Stat wallTimeMs,
      @Nullable Stat costUsd,
      List<TrialSummary> trialResults) {}

  /**
   * One check across the trials of a run.
   *
   * @param name the check's name, the same every trial
   * @param trials in how many trials the check was made
   * @param passed in how many it held
   * @param failed in how many it didn't
   * @param environmentBlocked in how many the environment kept it from being made
   * @param passRate {@code passed / trials}
   * @param flaky whether it held in some trials and failed in others
   */
  public record CheckRate(
      String name,
      int trials,
      int passed,
      int failed,
      int environmentBlocked,
      double passRate,
      boolean flaky) {
    /**
     * Whether the check held in every trial it was made in.
     *
     * @return true when it was made at least once and never failed or got blocked
     */
    public boolean alwaysPassed() {
      return trials > 0 && passed == trials;
    }
  }

  /**
   * A measure over the trials.
   *
   * @param min the least
   * @param median the middle value; the mean of the two middle values of an even count
   * @param max the most
   */
  public record Stat(double min, double median, double max) {}

  /**
   * One trial.
   *
   * @param trial the number of the trial, from 1
   * @param status the trial's status
   * @param turns how many turns the agent took
   * @param wallTimeMs how long the agent ran, in milliseconds
   * @param costUsd the cost in US dollars, or null when the agent didn't say
   * @param failedChecks the names of the checks that failed
   * @param blockedChecks the names of the checks the environment kept from being made
   * @param directory the trial's files, relative to the scorecard's directory
   */
  public record TrialSummary(
      int trial,
      Status status,
      int turns,
      long wallTimeMs,
      @Nullable Double costUsd,
      List<String> failedChecks,
      List<String> blockedChecks,
      String directory) {}
}
