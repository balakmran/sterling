package dev.balakmran.sterling.evals.agent;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * What an agent adapter needs to run an agent on a prepared project.
 *
 * @param skill the skill under test
 * @param project the project directory the agent works in
 * @param plugin the agent plugin directory to load
 * @param prompt the prompt to give the agent
 * @param work the run's work directory, where the adapter may keep state of its own
 * @param osv the frozen advisory database, or null when the fixture has none
 * @param model the model to ask for, or null for the agent's default
 * @param auditPermissions whether to leave blanket shell permission off, so a skill's own
 *     pre-approval of its scripts is what lets them run
 */
public record RunContext(
    String skill,
    Path project,
    Path plugin,
    String prompt,
    Path work,
    @Nullable Path osv,
    @Nullable String model,
    boolean auditPermissions) {}
