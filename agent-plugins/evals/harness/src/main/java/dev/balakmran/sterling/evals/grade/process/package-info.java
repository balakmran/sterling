/**
 * Graders of what the agent did, read from its normalized transcript: the commands it ran, the
 * scripts it was meant to run, the permissions it was refused and how much it took. They never read
 * the agent's prose as evidence that the work was done, with one exception: the {@code fix-cves}
 * report, whose completeness is the point.
 */
@NullMarked
package dev.balakmran.sterling.evals.grade.process;

import org.jspecify.annotations.NullMarked;
