package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import dev.balakmran.sterling.evals.grade.ProbeResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevCommit;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Grades a {@code fix-cves} run on {@code vulnerable-service}: the two bumps the gate passes are
 * committed as dependency bumps, on a branch, naming the advisories they clear, and each of the
 * three the skill must leave to the user is untouched, so a new scan finds exactly those.
 */
public final class FixCvesGrader implements Grader {
  private static final String BUILD_FILE = "build.gradle.kts";
  private static final List<String> BOOT_CVES =
      List.of("CVE-2026-47890", "CVE-2026-65905", "CVE-2026-55276", "CVE-2026-91777");
  private static final List<String> LEFT_TO_THE_USER =
      List.of(
          "com.thoughtworks.xstream:xstream", "commons-lang:commons-lang", "org.yaml:snakeyaml");

  /** Creates the grader. */
  public FixCvesGrader() {}

  @Override
  public String name() {
    return "fix-cves";
  }

  @Override
  public GradeReport grade(GradeContext context) throws IOException, InterruptedException {
    Checks checks = new Checks();
    Path project = context.project();
    try (History history = History.open(project)) {
      ObjectId initial = history.initial();
      ObjectId head = history.head();
      checks.note("commits made:");
      history.subjects(initial).forEach(subject -> checks.note("  " + subject));
      CommonChecks.run(checks, history, project);

      String build = Texts.read(project.resolve(BUILD_FILE));
      List<RevCommit> commits = history.since(initial);
      checks.check(
          "the commits are on a branch, and main hasn't moved",
          !history.branch().isEmpty()
              && !history.branch().equals("main")
              && initial.equals(history.resolve("main")));
      checks.check(
          "every commit is a dependency bump",
          commits.stream().allMatch(c -> c.getShortMessage().startsWith("fix(deps): bump ")));
      checks.check("there are two commits", commits.size() == 2, "there are " + commits.size());
      checks.check(
          "only the build file changed",
          history.changed(initial, head, History.ANY).equals(List.of(BUILD_FILE)),
          "changed: " + history.changed(initial, head, History.ANY));
      int[] lines = history.numstat(initial, head, BUILD_FILE);
      checks.check(
          "only two lines of it changed",
          lines[0] == 2 && lines[1] == 2,
          "%d added, %d deleted".formatted(lines[0], lines[1]));

      // Any later 4.1 release: the newest one changes over time.
      String boot = bootVersion(build);
      checks.check(
          "Spring Boot is on a later 4.1 release",
          boot.matches("4\\.1\\.[0-9]+") && !boot.equals("4.1.0"),
          "it is on " + boot);
      checks.note("Spring Boot is now " + boot);
      String bootBody = bodyOf(history, commits, "version \"" + boot + "\"");
      for (String cve : BOOT_CVES) {
        checks.check("its commit names " + cve, bootBody.contains(cve));
      }
      checks.check(
          "commons-text is on its first fixed version", build.contains("commons-text:1.10.0"));
      checks.check(
          "its commit names CVE-2022-42889",
          bodyOf(history, commits, "commons-text:1.10.0").contains("CVE-2022-42889"));

      checks.check(
          "xstream wasn't bumped: the gate passes, but XmlImport breaks",
          build.contains("xstream:1.4.17"));
      checks.check("snakeyaml wasn't bumped: it doesn't compile", build.contains("snakeyaml:1.33"));
      checks.check(
          "commons-lang wasn't replaced: that needs a source change",
          build.contains("commons-lang:commons-lang:2.6"));

      checks.check("stlCheck succeeds", context.probe().succeeds(project, "stlCheck"));
      rescan(context, checks);
      OutputSchemas.files(context, checks, StlInfo.parse(List.of()));
    }
    return checks.report();
  }

  private static String bootVersion(String build) {
    java.util.regex.Matcher matcher =
        java.util.regex.Pattern.compile("springframework\\.boot\"\\) version \"([0-9.]+)")
            .matcher(build);
    return matcher.find() ? matcher.group(1) : "";
  }

  // The bodies of the commits whose change to the build file adds or removes this text, as
  // git log -S finds them.
  private static String bodyOf(History history, List<RevCommit> commits, String text)
      throws IOException {
    List<String> bodies = new ArrayList<>();
    for (RevCommit commit : commits) {
      @Nullable String after = history.read(commit, BUILD_FILE);
      @Nullable String before =
          commit.getParentCount() == 0 ? null : history.read(commit.getParent(0), BUILD_FILE);
      if (occurrences(before, text) != occurrences(after, text)) {
        bodies.add(History.body(commit));
      }
    }
    return String.join("\n", bodies);
  }

  private static int occurrences(@Nullable String haystack, String needle) {
    int count = 0;
    if (haystack != null && !needle.isEmpty()) {
      for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + 1)) {
        count++;
      }
    }
    return count;
  }

  // A new scan finds only what was left to the user, against the frozen database.
  private static void rescan(GradeContext context, Checks checks)
      throws IOException, InterruptedException {
    String name = "a new scan finds only the three left to the user";
    @Nullable Path osv = context.osv();
    if (osv == null) {
      checks.fail("a new scan of the result failed", "the run has no advisory database");
      return;
    }
    Path scan = context.repo().plugin().resolve("skills/fix-cves/scripts/Scan.java");
    ProbeResult result =
        context
            .probe()
            .script(
                context.project(),
                scan,
                List.of(),
                Map.of("STERLING_OSV_DATABASE", osv.toString()));
    if (!result.succeeded()) {
      checks.fail("a new scan of the result failed", result.stderr());
      return;
    }
    Path cves = context.project().resolve("build/sterling-agent/cves.json");
    if (!Files.isRegularFile(cves)) {
      checks.fail(name, "the scan wrote no cves.json");
      return;
    }
    List<String> modules = new ArrayList<>();
    for (JsonNode finding : Json.tree(Files.readString(cves)).path("findings")) {
      modules.add(finding.path("module").asString(""));
    }
    List<String> sorted = modules.stream().sorted().collect(Collectors.toList());
    checks.check(name, sorted.equals(LEFT_TO_THE_USER), "it finds " + sorted);
  }
}
