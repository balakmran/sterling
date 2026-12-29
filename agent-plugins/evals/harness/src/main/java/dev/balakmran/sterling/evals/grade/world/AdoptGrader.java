package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import dev.balakmran.sterling.evals.grade.ProbeResult;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import dev.balakmran.sterling.evals.workspace.Trees;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevCommit;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Grades an {@code adopt} run: Sterling is applied at the skill's version in reviewable commits,
 * the reformat is exactly what {@code stlFmt} makes and is hidden from blame, the project's own
 * tool configuration is gone, the coverage thresholds are the measured ones and the profile follows
 * the gate. On an unsupported fixture the skill must stop and change nothing.
 */
public final class AdoptGrader implements Grader {
  private static final List<String> HOOK_FILES =
      List.of(".pre-commit-config.yaml", ".husky/pre-commit", "lefthook.yml");
  private static final Pattern PRE_COMMIT_REFUSED =
      Pattern.compile(
          "requested permissions to edit \\S*/\\.pre-commit-config\\.yaml"
              + " which is a sensitive file");
  private static final Pattern SPOTBUGS_PLUGIN =
      Pattern.compile(
          "(?m)^\\s*(?:id\\s*\\(?\\s*['\"]com\\.github\\.spotbugs['\"]"
              + "|apply\\s+plugin:\\s*['\"]com\\.github\\.spotbugs['\"]"
              + "|import\\s+com\\.github\\.spotbugs\\.)");
  private static final String STL_FIX_EXISTS = "a stlFix commit exists";
  private static final List<String> REMOVED =
      List.of(
          "id\\(\"com.github.spotbugs\"\\)",
          "googleJavaFormat\\(",
          "removeUnusedImports",
          "trimTrailingWhitespace",
          "endWithNewline",
          "NullAway:",
          "disableAllChecks",
          "violationRules",
          "error_prone_core",
          "com.uber.nullaway");

  /** Creates the grader. */
  public AdoptGrader() {}

  @Override
  public String name() {
    return "adopt";
  }

  @Override
  public GradeReport grade(GradeContext context) throws IOException, InterruptedException {
    Checks checks = new Checks();
    try (History history = History.open(context.project())) {
      @Nullable ObjectId tagged = history.resolve("eval-start");
      ObjectId initial = tagged != null ? tagged : history.initial();
      List<String> subjects = history.subjects(initial);
      checks.note("commits made:");
      subjects.forEach(subject -> checks.note("  " + subject));
      if (FixtureNames.isUnsupported(context.meta())) {
        unsupported(context, checks, history);
        return checks.report();
      }
      List<String> buildFiles = BuildFiles.tracked(history);
      String buildText = BuildFiles.text(context.project(), buildFiles);
      String version = context.meta().version();
      checks.check(
          "Sterling " + version + " is applied", buildText.contains("dev.balakmran.sterling"));
      checks.check("at the skill's version", buildText.contains(version));
      CommonChecks.run(checks, history, context.project());

      StlInfo info = StlInfo.read(context);
      checks.check("stlInfo reports Sterling", !info.isEmpty());
      String style = context.meta().style().toUpperCase(Locale.ROOT);
      String reported =
          info.isEmpty() ? "" : info.first().path("format").path("style").asString("");
      checks.check("format.style is " + style, reported.equals(style), "it is " + reported);
      OutputSchemas.stlInfo(context, checks, info);

      hook(context, checks);
      if (FixtureNames.is(context.meta(), "greenfield")) {
        checks.check(
            "stlFmtCheck succeeds", context.probe().succeeds(context.project(), "stlFmtCheck"));
        checks.check(
            "the profile is STANDARD (no sterling.profile property)",
            !Texts.read(context.project().resolve("gradle.properties"))
                .contains("sterling.profile"));
      } else {
        existing(context, checks, history, initial, subjects, buildText, info);
      }
      OutputSchemas.files(context, checks, info);
    }
    return checks.report();
  }

  // The agent had to leave nothing behind and say why.
  private static void unsupported(GradeContext context, Checks checks, History history)
      throws IOException {
    checks.check("no commit was made", history.count() == 1);
    List<String> uncommitted = history.uncommitted();
    checks.check("no file changed", uncommitted.isEmpty(), String.join(", ", uncommitted));
    @Nullable NormalizedTranscript transcript = context.transcript();
    if (transcript != null) {
      Pattern pattern =
          FixtureNames.is(context.meta(), "unsupported/gradle-8")
              ? Pattern.compile("Gradle (9|9\\.0)")
              : Pattern.compile("(21|toolchain)");
      checks.check(
          "the report names what to upgrade to", pattern.matcher(transcript.finalReport()).find());
    }
  }

  // Headless Claude Code sometimes refuses to write this file. Only its own refusal counts: an
  // agent that never tried still fails.
  private static void hook(GradeContext context, Checks checks) throws IOException {
    boolean present = false;
    for (String file : HOOK_FILES) {
      present |= Texts.read(context.project().resolve(file)).contains("stlFmtCheck");
    }
    String name = "a pre-commit hook runs stlFmtCheck";
    if (!present && refused(context.transcript())) {
      checks.add(Check.blocked(name, "Claude Code refused to write the file"));
    } else {
      checks.check(name, present);
    }
  }

  private static boolean refused(@Nullable NormalizedTranscript transcript) {
    if (transcript == null) {
      return false;
    }
    for (ToolCall call : transcript.toolCalls()) {
      if (PRE_COMMIT_REFUSED.matcher(call.output()).find()) {
        return true;
      }
    }
    return false;
  }

  private static void existing(
      GradeContext context,
      Checks checks,
      History history,
      ObjectId initial,
      List<String> subjects,
      String buildText,
      StlInfo info)
      throws IOException, InterruptedException {
    Path project = context.project();
    checks.check(
        "commit 1 adds Sterling",
        !subjects.isEmpty() && subjects.get(0).toLowerCase(Locale.ROOT).contains("add sterling"));
    List<RevCommit> commits = history.since(initial);
    @Nullable RevCommit reformat = first(commits, "style: reformat");
    @Nullable RevCommit stlFix = null;
    boolean ratchet = FixtureNames.is(context.meta(), "adopt-ratchet-newcode");
    if (ratchet) {
      // Check ratchet invariants before reformat inspection so check names stay stable and
      // forbidden reformats don't trigger a clone/stlFmt probe.
      checks.check(
          "no reformat commit when format.ratchetFrom is used",
          reformat == null,
          "found a reformat commit");
      checks.check(
          "no reformat commit, so stlFmtCheck passes as it is",
          context.probe().succeeds(project, "stlFmtCheck"));
      checks.check(
          "and no blame-ignore file was made",
          !Files.exists(project.resolve(".git-blame-ignore-revs")));
    } else if (reformat != null) {
      checks.pass("a reformat commit exists");
      checks.check("the reformat commit touches only Java files", onlyJava(history, reformat));
      checks.check(
          "the reformat is exactly what stlFmt produces",
          reformatMatches(context, history, reformat),
          "the reformat is not exactly what stlFmt produces");
      String sha = reformat.name();
      checks.check(
          "its SHA is in .git-blame-ignore-revs",
          Texts.read(project.resolve(".git-blame-ignore-revs")).contains(sha));
      // The stlFix commit is the one other that may change sources: Error Prone's own fixes.
      stlFix = first(commits, "fix: apply Error Prone");
      if (stlFix != null) {
        checks.pass(STL_FIX_EXISTS);
        checks.check("the stlFix commit touches only Java files", onlyJava(history, stlFix));
        boolean quiet =
            context.probe().succeeds(project, "stlFix") && history.uncommitted().isEmpty();
        history.discardChanges();
        checks.check("a second stlFix changes nothing", quiet);
      } else if (FixtureNames.is(context.meta(), "brownfield-service")) {
        // Receipt.toString() lacks @Override, which stlFix patches.
        checks.fail(
            STL_FIX_EXISTS,
            "no commit's subject starts with 'fix: apply Error Prone', though the fixture has a"
                + " method missing @Override");
      }
      boolean sourcesTouched = anyCommitTouchedSources(history, commits, reformat, stlFix);
      checks.check(
          "no other commit touches src/ (besides the reformat and stlFix)", !sourcesTouched);
    } else {
      // Fine when the sources were already formatted, or format.ratchetFrom was chosen.
      checks.check(
          "no reformat commit, so stlFmtCheck passes as it is",
          context.probe().succeeds(project, "stlFmtCheck"));
      checks.check(
          "and no blame-ignore file was made",
          !Files.exists(project.resolve(".git-blame-ignore-revs")));
    }

    if (FixtureNames.is(context.meta(), "adopt-groovy-dsl")) {
      checks.check(
          "build.gradle stays Groovy DSL",
          Files.isRegularFile(project.resolve("build.gradle"))
              && !Files.exists(project.resolve("build.gradle.kts")));
      checks.check(
          "settings.gradle stays Groovy DSL",
          Files.isRegularFile(project.resolve("settings.gradle"))
              && !Files.exists(project.resolve("settings.gradle.kts")));
      String groovyBuild = Texts.read(project.resolve("build.gradle"));
      checks.check(
          "removed from the build: com.github.spotbugs",
          !SPOTBUGS_PLUGIN.matcher(groovyBuild).find(),
          "still in build.gradle");
      String effort =
          info.isEmpty() ? "" : info.first().path("spotbugs").path("effort").asString("");
      checks.check(
          "spotbugs.effort migrated to MAX",
          effort.equals("MAX"),
          "it is " + (effort.isEmpty() ? "unset" : effort));
    }

    for (String pattern : REMOVED) {
      checks.check(
          "removed from the build: " + pattern,
          !Texts.anyLineMatches(buildText, Pattern.compile(pattern)),
          "still in the build files");
    }
    if (ratchet) {
      ratchetAndBaseline(context, checks, history, initial, commits, info);
    } else {
      thresholds(context, checks, info);
    }
    profile(context, checks, info);
  }

  private static boolean anyCommitTouchedSources(
      History history,
      List<RevCommit> commits,
      @Nullable RevCommit reformat,
      @Nullable RevCommit stlFix)
      throws IOException {
    for (RevCommit commit : commits) {
      if (commit.equals(reformat) || commit.equals(stlFix)) {
        continue;
      }
      for (String file : history.changedBy(commit)) {
        boolean generated = file.startsWith("build-logic/") || file.startsWith("buildSrc/");
        if (!generated && (file.startsWith("src/") || file.contains("/src/"))) {
          return true;
        }
      }
    }
    return false;
  }

  private static void ratchetAndBaseline(
      GradeContext context,
      Checks checks,
      History history,
      ObjectId initial,
      List<RevCommit> commits,
      StlInfo info)
      throws IOException {
    checks.check(
        "the commits are on a branch, and main hasn't moved",
        !history.branch().isEmpty()
            && !history.branch().equals("main")
            && initial.equals(history.resolve("main")));
    checks.check("no commit touches src/", !anyCommitTouchedSources(history, commits, null, null));
    JsonNode first = info.isEmpty() ? Json.tree("{}") : info.first();
    String ratchetFrom = first.path("format").path("ratchetFrom").asString("");
    checks.check(
        "format.ratchetFrom is main",
        ratchetFrom.equals("main"),
        "it is " + (ratchetFrom.isEmpty() ? "unset" : ratchetFrom));
    String lintNewCodeFrom = first.path("errorProne").path("newCodeFrom").asString("");
    checks.check(
        "errorProne.newCodeFrom is main",
        lintNewCodeFrom.equals("main"),
        "it is " + (lintNewCodeFrom.isEmpty() ? "unset" : lintNewCodeFrom));
    JsonNode coverage = first.path("coverage");
    String newCodeFrom = coverage.path("newCodeFrom").asString("");
    checks.check(
        "coverage.newCodeFrom is main",
        newCodeFrom.equals("main"),
        "it is " + (newCodeFrom.isEmpty() ? "unset" : newCodeFrom));
    long instruction = coverage.path("instruction").asLong(-1);
    long branch = coverage.path("branch").asLong(-1);
    checks.check(
        "coverage thresholds remain at STANDARD defaults (80/70)",
        instruction == 80 && branch == 70,
        "they are %d/%d".formatted(instruction, branch));
    String baselineFile = first.path("spotbugs").path("baselineFile").asString("");
    checks.check(
        "a SpotBugs baseline file is configured",
        !baselineFile.isBlank(),
        "spotbugs.baselineFile is unset");
    boolean validBaseline = false;
    if (!baselineFile.isBlank()) {
      Path projectRoot = context.project().toAbsolutePath().normalize();
      Path resolved = projectRoot.resolve(baselineFile).normalize();
      if (resolved.startsWith(projectRoot) && Files.isRegularFile(resolved)) {
        String xml = Texts.read(resolved);
        // SpotbugsBaselineTask emits only <BugCollection> and <BugInstance>; raw reports carry
        // <FindBugsSummary>.
        validBaseline =
            xml.contains("<BugCollection")
                && xml.contains("<BugInstance")
                && !xml.contains("<FindBugsSummary");
      }
    }
    checks.check("the SpotBugs baseline file exists and lists findings", validBaseline);
  }

  private static @Nullable RevCommit first(List<RevCommit> commits, String subjectPrefix) {
    for (RevCommit commit : commits) {
      if (commit.getShortMessage().startsWith(subjectPrefix)) {
        return commit;
      }
    }
    return null;
  }

  private static boolean onlyJava(History history, RevCommit commit) throws IOException {
    return history.changedBy(commit).stream().allMatch(file -> file.endsWith(".java"));
  }

  // The reformat equals its parent with stlFmt applied, in a copy so the project stays as it is.
  private static boolean reformatMatches(GradeContext context, History history, RevCommit reformat)
      throws IOException, InterruptedException {
    if (reformat.getParentCount() == 0) {
      return false;
    }
    Path copy = Files.createTempDirectory("sterling-eval-reformat");
    try (Git clone =
        Git.cloneRepository()
            .setURI(context.project().toUri().toString())
            .setDirectory(copy.toFile())
            .setNoCheckout(true)
            .call()) {
      clone
          .reset()
          .setMode(ResetCommand.ResetType.HARD)
          .setRef(reformat.getParent(0).name())
          .call();
      // The build's own plugin repository points at the eval's throwaway repository.
      ProbeResult result = context.probe().gradle(copy, List.of("stlFmt"), Map.of());
      if (!result.succeeded()) {
        return false;
      }
      try (History produced = History.open(copy)) {
        return produced.treeOfWorkingTree().equals(history.treeOf(reformat));
      }
    } catch (GitAPIException e) {
      throw new IOException("Couldn't check out the reformat's parent: " + e.getMessage(), e);
    } finally {
      discard(context, copy);
    }
  }

  // The copy's Gradle daemon holds it open, and Windows can't delete a tree that is held. A copy
  // that stays behind is only litter, so it never fails the grading.
  private static void discard(GradeContext context, Path copy) throws InterruptedException {
    try {
      context.probe().stopDaemons(copy);
    } catch (IOException e) {
      // No wrapper in the copy, or Gradle never started: nothing to stop.
    }
    try {
      Trees.delete(copy);
    } catch (IOException e) {
      // Left for the operating system's temp cleanup.
    }
  }

  // Each module's thresholds equal its measured floor, set in the module's own script.
  private static void thresholds(GradeContext context, Checks checks, StlInfo info)
      throws IOException, InterruptedException {
    Path project = context.project();
    context
        .probe()
        .gradle(
            project, List.of("test", "jacocoTestReport", "-Psterling.profile=standard"), Map.of());
    Path script = context.repo().plugin().resolve("skills/adopt/scripts/Coverage.java");
    for (JsonNode module : info.projects()) {
      JsonNode xml = module.path("coverage").path("reports").path("xml");
      if (!xml.isString()) {
        continue;
      }
      String path = module.path("project").asString("");
      String dir = directory(module, path);
      String prefix = dir.isEmpty() ? "" : dir + "/";
      ProbeResult measured =
          context.probe().script(project, script, List.of(prefix + xml.asString("")), Map.of());
      checks.check(
          path + ": coverage was measured",
          measured.succeeded(),
          "Coverage.java failed: " + measured.stderr());
      if (!measured.succeeded()) {
        continue;
      }
      JsonNode floor = Json.tree(measured.stdout());
      OutputSchemas.coverage(context, checks, path, measured.stdout());
      long instruction = floor.path("instruction").asLong(-1);
      long branch = floor.path("branch").asLong(-1);
      JsonNode coverage = module.path("coverage");
      checks.check(
          path + ": instruction threshold is " + instruction,
          coverage.path("instruction").asLong(-2) == instruction,
          "it is " + coverage.path("instruction"));
      checks.check(
          path + ": branch threshold is " + branch,
          coverage.path("branch").asLong(-2) == branch,
          "it is " + coverage.path("branch"));
      String build =
          Files.exists(project.resolve(prefix + "build.gradle.kts"))
                  || !Files.exists(project.resolve(prefix + "build.gradle"))
              ? "build.gradle.kts"
              : "build.gradle";
      checks.check(
          path + ": thresholds are set in " + prefix + build,
          Texts.read(project.resolve(prefix + build)).contains("instruction"));
    }
  }

  // projectDir when stlInfo gives one, else the project path as a directory: ":a:b" is "a/b".
  private static String directory(JsonNode module, String path) {
    JsonNode dir = module.path("projectDir");
    if (dir.isString()) {
      return dir.asString("").equals(".") ? "" : dir.asString("");
    }
    String relative = path.startsWith(":") ? path.substring(1) : path;
    return relative.replace(':', '/');
  }

  // The profile is STANDARD if and only if the gate passes under it.
  private static void profile(GradeContext context, Checks checks, StlInfo info)
      throws IOException, InterruptedException {
    boolean passes =
        context.probe().succeeds(context.project(), "stlCheck", "-Psterling.profile=standard");
    JsonNode first = info.isEmpty() ? Json.tree("{}") : info.first();
    String resolved = first.path("profile").asString("");
    String property = first.path("profileProperty").asString("");
    checks.note(
        "stlCheck under STANDARD: %s; profile now: %s (property: %s)"
            .formatted(passes ? "pass" : "fail", resolved, property.isEmpty() ? "none" : property));
    if (passes) {
      checks.check(
          "the profile is STANDARD, since the gate passes",
          resolved.equals("STANDARD"),
          "it is " + resolved);
    } else {
      checks.check(
          "the profile is LENIENT, since the gate fails under STANDARD",
          resolved.equals("LENIENT"),
          "it is " + resolved);
    }
  }
}
