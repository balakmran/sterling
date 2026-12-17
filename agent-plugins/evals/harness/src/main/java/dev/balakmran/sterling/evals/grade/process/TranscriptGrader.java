package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.io.IOException;
import org.jspecify.annotations.Nullable;

/**
 * A grader of the transcript. A run with none, such as one {@code verify} grades after another
 * harness played the agent, has nothing to say about what the agent did, so it reports nothing
 * rather than failing.
 */
public abstract class TranscriptGrader implements Grader {
  /** For subclasses. */
  protected TranscriptGrader() {}

  @Override
  public final GradeReport grade(GradeContext context) throws IOException {
    @Nullable NormalizedTranscript transcript = context.transcript();
    if (transcript == null) {
      return GradeReport.empty();
    }
    return grade(context, transcript);
  }

  /**
   * Grades what the agent did.
   *
   * @param context the run
   * @param transcript what the agent did
   * @return what was found
   * @throws IOException if a file of the run can't be read
   */
  protected abstract GradeReport grade(GradeContext context, NormalizedTranscript transcript)
      throws IOException;
}
