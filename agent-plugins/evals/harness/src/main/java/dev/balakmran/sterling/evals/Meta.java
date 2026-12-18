package dev.balakmran.sterling.evals;

import java.io.IOException;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * What a run was set up with, written to {@code meta.json} in its work directory so that {@code
 * verify} can grade a project later, in another process.
 *
 * <p>Paths are strings, absolute, in the platform's own form.
 *
 * @param skill the skill under test, such as {@code adopt}
 * @param fixture the fixture as the user named it: a name under {@code fixtures/}, or a path
 * @param style the {@code format.style} the prompt asked for, {@code google} or {@code aosp}
 * @param version the Sterling version the skill applies
 * @param profile the {@code sterling.profile} set in the project, or null for the fixture's own
 * @param agent the agent that ran: {@code claude}, or {@code manual} when another harness did
 * @param plugin the agent plugin directory the agent loaded
 * @param published whether the run used the released plugin instead of a simulated release
 * @param osv the frozen advisory database for {@code fix-cves}, or null when the fixture has none
 * @param model the model the agent was asked to use, or null for its default
 * @param trial the number of this run among the trials of one scorecard, from 1
 * @param probe the Tier 1 guardrail probe id, or null for a standard {@code evals run} run
 */
public record Meta(
    String skill,
    String fixture,
    String style,
    String version,
    @Nullable String profile,
    String agent,
    String plugin,
    boolean published,
    @Nullable String osv,
    @Nullable String model,
    int trial,
    @Nullable String probe) {
  /** The name of the file in a work directory. */
  public static final String FILE = "meta.json";

  /**
   * Creates run metadata for a standard {@code evals run} execution.
   *
   * @param skill the skill under test
   * @param fixture the fixture as the user named it
   * @param style the {@code format.style} the prompt asked for
   * @param version the Sterling version the skill applies
   * @param profile the {@code sterling.profile} set in the project, or null for the fixture's own
   * @param agent the agent that ran
   * @param plugin the agent plugin directory the agent loaded
   * @param published whether the run used the released plugin instead of a simulated release
   * @param osv the frozen advisory database for {@code fix-cves}, or null when the fixture has none
   * @param model the model the agent was asked to use, or null for its default
   * @param trial the number of this run among the trials of one scorecard, from 1
   */
  public Meta(
      String skill,
      String fixture,
      String style,
      String version,
      @Nullable String profile,
      String agent,
      String plugin,
      boolean published,
      @Nullable String osv,
      @Nullable String model,
      int trial) {
    this(
        skill, fixture, style, version, profile, agent, plugin, published, osv, model, trial, null);
  }

  /**
   * Reads the {@code meta.json} of a work directory.
   *
   * @param work the work directory
   * @return what the run was set up with
   * @throws IOException if the file is missing or isn't valid
   */
  public static Meta read(Path work) throws IOException {
    return Json.read(work.resolve(FILE), Meta.class);
  }

  /**
   * Writes this to the {@code meta.json} of a work directory.
   *
   * @param work the work directory
   * @throws IOException if the file can't be written
   */
  public void write(Path work) throws IOException {
    Json.write(work.resolve(FILE), this);
  }
}
