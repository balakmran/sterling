package dev.balakmran.sterling.evals.grade;

import dev.balakmran.sterling.evals.Meta;
import dev.balakmran.sterling.evals.Repo;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * Everything a grader may look at.
 *
 * @param repo the Sterling checkout, for the schemas, the fixtures and the agent plugin's scripts
 * @param meta what the run was set up with
 * @param project the project the agent worked in, a git repository
 * @param osv the frozen advisory database, or null when the fixture has none
 * @param probe how to run Gradle and the agent plugin's scripts in the project
 * @param transcript what the agent did, or null when nothing recorded it, as after a manual run
 */
public record GradeContext(
    Repo repo,
    Meta meta,
    Path project,
    @Nullable Path osv,
    GradleProbe probe,
    @Nullable NormalizedTranscript transcript) {}
