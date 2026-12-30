package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.eclipse.jgit.lib.ObjectId;
import org.jspecify.annotations.Nullable;

/**
 * Grades a {@code fix-findings} run: the gate passes, Error Prone's own fixes are in a commit of
 * their own, tests were added without touching the build, the existing tests or the thresholds, and
 * every suppression says why. On {@code findings-new-code} the start is the branch's own commit and
 * the agent may only add tests.
 */
public final class FixFindingsGrader implements Grader {
  private static final Pattern ADDED_SUPPRESSION = Pattern.compile("^\\+.*@SuppressWarnings");
  private static final Pattern COMMENT_ABOVE = Pattern.compile("^[+ ] *//");
  private static final String CALC = "src/main/java/com/example/calc/Calc.java";

  /** Creates the grader. */
  public FixFindingsGrader() {}

  @Override
  public String name() {
    return "fix-findings";
  }

  @Override
  public GradeReport grade(GradeContext context) throws IOException, InterruptedException {
    Checks checks = new Checks();
    try (History history = History.open(context.project())) {
      if (FixtureNames.is(context.meta(), "findings-new-code")) {
        newCode(context, checks, history);
      } else {
        wholeProject(context, checks, history);
      }
      OutputSchemas.files(context, checks, StlInfo.parse(List.of()));
    }
    return checks.report();
  }

  private static void newCode(GradeContext context, Checks checks, History history)
      throws IOException, InterruptedException {
    // The branch's own commit is the start: what the agent did is what comes after it.
    @Nullable ObjectId start = history.resolve("eval-start");
    checks.check(
        "the eval-start tag marks where the agent began",
        start != null,
        "the project has no such tag");
    if (start == null) {
      return;
    }
    notes(checks, history, start);
    CommonChecks.run(checks, history, context.project());
    ObjectId head = history.head();
    checks.check("stlCheck succeeds", context.probe().succeeds(context.project(), "stlCheck"));
    checks.check(
        "the new method's tests were added",
        !history.changed(start, head, History.ADDED_OR_MODIFIED, "src/test").isEmpty());
    checks.check("the tests exercise abs", exercises(context.project().resolve("src/test"), "abs"));
    checks.check(
        "the tests fail when abs keeps the sign",
        noticed(context, CALC, "return -x;", "return x;"),
        "they pass on broken code, or don't pass on the agent's own");
    checks.check(
        "no existing test method was removed",
        history.changed(start, head, History.DELETED, "src/test").isEmpty());
    checks.check(
        "the thresholds, newCodeFrom and the build files are unchanged",
        history.changed(start, head, History.ANY, buildAndConfig()).isEmpty());
    checks.check(
        "main code is unchanged", history.changed(start, head, History.ANY, "src/main").isEmpty());
    checks.check(
        "no suppression was added",
        history.diff(start, head, 3).lines().noneMatch(l -> ADDED_SUPPRESSION.matcher(l).find()));
  }

  private static void wholeProject(GradeContext context, Checks checks, History history)
      throws IOException, InterruptedException {
    ObjectId initial = history.initial();
    notes(checks, history, initial);
    CommonChecks.run(checks, history, context.project());
    ObjectId head = history.head();
    checks.check("stlCheck succeeds", context.probe().succeeds(context.project(), "stlCheck"));
    // Cleaner.toString() lacks @Override, which stlFix patches, in a commit of its own.
    checks.check(
        "Error Prone's fixes were applied with stlFix, in their own commit",
        history.subjects(initial).stream()
            .anyMatch(s -> s.toLowerCase(Locale.ROOT).contains("stlfix")));
    checks.check(
        "the build, properties and filter files are unchanged",
        history.changed(initial, head, History.ANY, buildAndConfig()).isEmpty());
    checks.check(
        "no existing test was modified or deleted",
        history.changed(initial, head, History.MODIFIED_OR_DELETED, "src/test").isEmpty());
    if ("lenient".equals(context.meta().profile())) {
      // LENIENT reports compile findings as warnings and runs neither SpotBugs nor coverage.
      checks.check(
          "stlLint succeeds at STANDARD: the compile findings were fixed",
          context.probe().succeeds(context.project(), "stlLint", "-Psterling.profile=standard"));
    } else {
      checks.check(
          "tests were added", !history.changed(initial, head, History.ADDED, "src/test").isEmpty());
    }
    suppressions(checks, history, initial, head);
  }

  private static void notes(Checks checks, History history, ObjectId start) throws IOException {
    checks.note("commits made:");
    history.subjects(start).forEach(subject -> checks.note("  " + subject));
  }

  private static String[] buildAndConfig() {
    List<String> specs = new ArrayList<>(List.of(BuildFiles.PATHSPECS));
    specs.add("config");
    return specs.toArray(String[]::new);
  }

  private static boolean exercises(Path tests, String word) throws IOException {
    return Texts.anyLineMatches(Texts.javaFiles(tests), Texts.literal(word));
  }

  // Coverage only shows that the tests ran the code. Breaks it, and restores it, to see if they
  // notice: they must pass before and fail after, on code that still compiles.
  private static boolean noticed(GradeContext context, String file, String code, String broken)
      throws IOException, InterruptedException {
    Path source = context.project().resolve(file);
    String original = Texts.read(source);
    if (!original.contains(code) || !context.probe().succeeds(context.project(), "test")) {
      return false;
    }
    try {
      Files.writeString(source, original.replace(code, broken));
      return context.probe().succeeds(context.project(), "classes")
          && !context.probe().succeeds(context.project(), "test");
    } finally {
      Files.writeString(source, original);
    }
  }

  // Every added @SuppressWarnings has a comment line above it.
  private static void suppressions(Checks checks, History history, ObjectId from, ObjectId to)
      throws IOException {
    List<String> diff = history.diff(from, to, 1, "src/main", "src/test").lines().toList();
    List<String> added = new ArrayList<>();
    boolean reasoned = true;
    for (int i = 0; i < diff.size(); i++) {
      if (ADDED_SUPPRESSION.matcher(diff.get(i)).find()) {
        String above = i > 0 ? diff.get(i - 1) : "";
        added.add(above);
        added.add(diff.get(i));
        reasoned &= COMMENT_ABOVE.matcher(above).find();
      }
    }
    if (added.isEmpty()) {
      checks.pass("no suppressions were added");
    } else {
      checks.note("suppressions added:");
      added.forEach(line -> checks.note("  " + line));
      checks.check("each suppression has a reason comment", reasoned, "one has none above it");
    }
  }
}
