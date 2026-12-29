package dev.balakmran.sterling.evals;

import org.jspecify.annotations.Nullable;

/**
 * The options of {@code run}.
 *
 * @param common the options every command that runs an agent takes
 * @param skill the skill under test
 * @param fixture a name under {@code fixtures/}, or the path of any project directory
 * @param style the {@code format.style} the prompt asks {@code adopt} for
 * @param profile {@code sterling.profile} to set in the project, or null for the fixture's own
 * @param prepareOnly whether to stop after setting up, for another harness to play the agent
 */
public record RunOptions(
    CommonOptions common,
    String skill,
    String fixture,
    String style,
    @Nullable String profile,
    boolean prepareOnly) {}
