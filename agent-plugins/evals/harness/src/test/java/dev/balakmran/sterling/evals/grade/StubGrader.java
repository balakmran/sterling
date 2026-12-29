package dev.balakmran.sterling.evals.grade;

import java.util.List;
import java.util.function.Function;

/**
 * A grader that reports what a test says.
 *
 * @param name the grader's name
 * @param grading what it reports for a context
 */
public record StubGrader(String name, Function<GradeContext, GradeReport> grading)
    implements Grader {

  /** A grader that reports the same checks every time. */
  public static Grader of(String name, Check... checks) {
    return new StubGrader(name, context -> GradeReport.of(List.of(checks)));
  }

  @Override
  public GradeReport grade(GradeContext context) {
    return grading.apply(context);
  }
}
