package dev.balakmran.sterling.evals.grade;

import java.io.IOException;

/**
 * Checks one aspect of a run. A grader is either of the world's state, reading the project's git
 * history, files and Gradle's outcomes, or of the process, reading the transcript; neither reads
 * the agent's prose as evidence that the work was done.
 */
public interface Grader {

  /**
   * A short name for the grader, such as {@code adopt} or {@code forbidden-commands}.
   *
   * @return the name
   */
  String name();

  /**
   * Grades a run.
   *
   * @param context what the run produced
   * @return what was found
   * @throws IOException if the project or its files can't be read
   * @throws InterruptedException if this thread is interrupted while Gradle runs
   */
  GradeReport grade(GradeContext context) throws IOException, InterruptedException;
}
