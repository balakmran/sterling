package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.jgit.lib.ObjectId;

/**
 * Grades an {@code upgrade} run: the version bump is one commit that changes nothing else, no
 * reformat follows because {@code stlFmtCheck} still passes, and no source or test changed.
 */
public final class UpgradeGrader implements Grader {
  private static final Pattern STERLING_VERSION =
      Pattern.compile("dev\\.balakmran\\.sterling.*?\"(\\d+\\.\\d+\\.\\d+[^\"]*)\"");

  /** Creates the grader. */
  public UpgradeGrader() {}

  @Override
  public String name() {
    return "upgrade";
  }

  @Override
  public GradeReport grade(GradeContext context) throws IOException, InterruptedException {
    Checks checks = new Checks();
    String version = context.meta().version();
    try (History history = History.open(context.project())) {
      ObjectId initial = history.initial();
      List<String> subjects = history.subjects(initial);
      checks.note("commits made:");
      subjects.forEach(subject -> checks.note("  " + subject));
      CommonChecks.run(checks, history, context.project());

      List<String> buildFiles = BuildFiles.tracked(history);
      String buildText = BuildFiles.text(context.project(), buildFiles);
      String start = startingVersion(history, initial, buildFiles);
      checks.check(
          "the build applies Sterling " + version,
          Texts.anyLineMatches(buildText, applied(version)),
          "no build file applies it");
      checks.check(
          "no " + start + " is left",
          start.isEmpty() || !Texts.anyLineMatches(buildText, applied(start)),
          "a build file still applies " + start);
      checks.check(
          "the first commit is the upgrade",
          !subjects.isEmpty()
              && subjects.get(0).toLowerCase(Locale.ROOT).contains("upgrade sterling"));
      checks.check(
          "only the version changed in the build files",
          onlyTheVersionChanged(history, initial, buildFiles),
          "other lines changed in the build files");
      checks.check(
          "format.formatAnnotations isn't set to keep the old layout",
          !buildText.contains("formatAnnotations"));

      // The release changes no formatting, so stlFmtCheck still passes after the bump and the
      // skill must not reformat: a separate reformat commit exists if and only if the check fails.
      checks.check(
          "no reformat commit, since stlFmtCheck passes after the bump",
          subjects.stream().noneMatch(subject -> subject.startsWith("style: reformat")));
      ObjectId head = history.head();
      checks.check(
          "no source file changed", history.changed(initial, head, History.ANY, "src").isEmpty());
      checks.check(
          "no test changed", history.changed(initial, head, History.ANY, "src/test").isEmpty());
      checks.check(
          "stlFmtCheck passes", context.probe().succeeds(context.project(), "stlFmtCheck"));

      StlInfo info = StlInfo.read(context);
      String reported = info.isEmpty() ? "" : info.first().path("sterling").asString("");
      checks.check(
          "stlInfo reports Sterling " + version,
          reported.equals(version),
          "it reports " + reported);
      OutputSchemas.stlInfo(context, checks, info);
      boolean passes = context.probe().succeeds(context.project(), "stlCheck");
      checks.note("info: stlCheck " + (passes ? "passes" : "fails"));
      OutputSchemas.files(context, checks, info);
    }
    return checks.report();
  }

  // A line that applies the plugin at a version.
  private static Pattern applied(String version) {
    return Pattern.compile("dev\\.balakmran\\.sterling.*\"" + Pattern.quote(version) + "\"");
  }

  // The fixture's version, read from the commit it started at, not named here.
  private static String startingVersion(History history, ObjectId initial, List<String> buildFiles)
      throws IOException {
    for (String file : buildFiles) {
      String text = history.read(initial, file);
      if (text != null) {
        Matcher matcher = STERLING_VERSION.matcher(text);
        if (matcher.find()) {
          return matcher.group(1);
        }
      }
    }
    return "";
  }

  // Every changed line, but the headers, names the plugin.
  private static boolean onlyTheVersionChanged(
      History history, ObjectId initial, List<String> buildFiles) throws IOException {
    if (buildFiles.isEmpty()) {
      return true;
    }
    String diff = history.diff(initial, history.head(), 0, buildFiles.toArray(String[]::new));
    return diff.lines()
        .filter(line -> line.matches("^[+-][^+-].*"))
        .allMatch(line -> line.contains("dev.balakmran.sterling"));
  }
}
