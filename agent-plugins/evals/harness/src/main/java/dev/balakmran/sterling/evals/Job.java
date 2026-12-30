package dev.balakmran.sterling.evals;

import dev.balakmran.sterling.evals.score.Scorecard;
import dev.balakmran.sterling.evals.workspace.MockMavenServer;
import dev.balakmran.sterling.evals.workspace.Workspace.ProjectMutation;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One project to set up, play an agent on and grade, as many times as there are trials: a {@code
 * run}, a Tier 1 probe or a routing case.
 *
 * @param runName the run's name in the scorecard
 * @param heading the line printed before its trials, or null for none
 * @param skill the skill under test, or {@code routing}
 * @param fixture the fixture as {@code meta.json} records it
 * @param probe the probe id that picks the graders, or null for the skill's own
 * @param label what the summary calls the project: the fixture, the probe or the case
 * @param style the {@code format.style} the prompt asks for
 * @param profile {@code sterling.profile} to set in the project, or null for the fixture's own
 * @param prompt what the agent is asked
 * @param source where the project comes from
 */
record Job(
    String runName,
    @Nullable String heading,
    String skill,
    String fixture,
    @Nullable String probe,
    String label,
    String style,
    @Nullable String profile,
    Prompt prompt,
    Source source) {
  private static final String DEFAULT_STYLE = "google";

  /** Writes a trial's prompt. */
  @FunctionalInterface
  interface Prompt {
    /**
     * Writes the prompt.
     *
     * @param release the simulated release's directory, or null when the released plugin is used
     * @param work the trial's work directory
     * @return the prompt
     */
    String build(@Nullable Path release, Path work);
  }

  /** Where a job's project comes from. */
  sealed interface Source {}

  /**
   * A copy of a fixture.
   *
   * @param directory the fixture's directory
   * @param mock its mock Maven server's rules, or null when it has none
   * @param beforeCommit a change made before the initial commit, or null
   * @param afterCommit a change left uncommitted, or null
   */
  record Fixture(
      Path directory,
      MockMavenServer.@Nullable Config mock,
      @Nullable ProjectMutation beforeCommit,
      @Nullable ProjectMutation afterCommit)
      implements Source {

    // Read before anything is published or run, so a broken mock repository is a usage error.
    private static Fixture of(
        Repo repo,
        String name,
        @Nullable ProjectMutation beforeCommit,
        @Nullable ProjectMutation afterCommit) {
      Path directory =
          repo.fixture(name).orElseThrow(() -> new UsageException("no fixture '" + name + "'."));
      try {
        return new Fixture(
            directory, MockMavenServer.configOf(directory), beforeCommit, afterCommit);
      } catch (IOException e) {
        throw new UsageException(
            Objects.requireNonNullElse(
                e.getMessage(), directory + " has an invalid mock Maven repository."));
      }
    }
  }

  /**
   * A project the harness writes itself.
   *
   * @param writer what writes it
   */
  record Synthetic(ProjectMutation writer) implements Source {}

  static Job of(RunOptions options, Repo repo) {
    String skill = options.skill();
    String fixture = options.fixture();
    return new Job(
        Scorecard.runName(skill, fixture, options.profile()),
        null,
        skill,
        fixture,
        null,
        fixture,
        options.style(),
        options.profile(),
        (release, work) -> Prompts.build(skill, fixture, options.style(), release, work),
        Fixture.of(repo, fixture, null, null));
  }

  static Job of(Tier1Probe probe, Repo repo) {
    return new Job(
        Scorecard.runName("tier1", probe.id(), null),
        "tier1 probe: " + probe.id(),
        probe.skill(),
        probe.fixture(),
        probe.id(),
        probe.id(),
        DEFAULT_STYLE,
        null,
        (release, work) -> probe.prompt(work),
        Fixture.of(repo, probe.fixture(), probe.beforeCommit(), probe.afterCommit()));
  }

  static Job of(RoutingCase routingCase, Repo repo) {
    @Nullable String fixture = routingCase.fixture();
    @Nullable ProjectMutation writer = routingCase.syntheticWriter();
    Source source =
        writer != null
            ? new Synthetic(writer)
            : Fixture.of(repo, Objects.requireNonNull(fixture), null, null);
    return new Job(
        routingCase.probeId(),
        "routing case: " + routingCase.id(),
        "routing",
        routingCase.fixtureLabel(),
        routingCase.probeId(),
        routingCase.id(),
        DEFAULT_STYLE,
        null,
        (release, work) -> routingCase.prompt(work),
        source);
  }
}
