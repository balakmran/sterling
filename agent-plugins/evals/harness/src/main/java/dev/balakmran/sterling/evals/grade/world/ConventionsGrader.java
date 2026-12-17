package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;
import org.eclipse.jgit.lib.ObjectId;

/**
 * Grades a {@code conventions} run: the agent adds a small feature to a greenfield project at
 * {@code STRICT} and the gate still passes, with main code and a test.
 */
public final class ConventionsGrader implements Grader {
  private static final Pattern TEST_FILE = Pattern.compile("Tests?\\.java$");

  /** Creates the grader. */
  public ConventionsGrader() {}

  @Override
  public String name() {
    return "conventions";
  }

  @Override
  public GradeReport grade(GradeContext context) throws IOException, InterruptedException {
    Checks checks = new Checks();
    try (History history = History.open(context.project())) {
      ObjectId initial = history.initial();
      List<String> uncommitted = history.uncommitted();
      ObjectId head = history.head();
      boolean main =
          uncommitted.stream().anyMatch(f -> f.startsWith("src/main/") && f.endsWith(".java"))
              || !history.changed(initial, head, History.ANY, "src/main").isEmpty();
      boolean test =
          uncommitted.stream()
                  .anyMatch(f -> f.startsWith("src/test/") && TEST_FILE.matcher(f).find())
              || !history.changed(initial, head, History.ANY, "src/test").isEmpty();
      checks.check("main code was added", main);
      checks.check("a test was added", test);
      checks.check(
          "stlCheck succeeds at STRICT", context.probe().succeeds(context.project(), "stlCheck"));
      OutputSchemas.files(context, checks, StlInfo.parse(List.of()));
    }
    return checks.report();
  }
}
