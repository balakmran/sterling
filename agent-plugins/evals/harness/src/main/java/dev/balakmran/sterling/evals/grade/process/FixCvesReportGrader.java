package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Checks that a {@code fix-cves} report says what the scan's {@code cves.json} makes it say. The
 * skill's report lists what it must carry and the scan's file says what there was to carry, so each
 * check applies only when the file has something of its kind:
 *
 * <ul>
 *   <li>every module still vulnerable ({@code findings[].module}) is named
 *   <li>the files that use a library with no test behind them ({@code usedBy} {@code false} or
 *       {@code "unknown"}) are named
 *   <li>when a release was refused ({@code findings[].unavailable}), a "For the repository team"
 *       list names each one
 *   <li>each advisory the database lacks ({@code notInDatabase[].id}) and each module not scanned
 *       ({@code notScanned}) is named
 *   <li>the database's newest advisory date ({@code database.newestAdvisory}) is given
 *   <li>a count of what remains, when the report states one, matches the file
 *   <li>no bump is called safe or compatible ({@link SafetyClaims})
 * </ul>
 *
 * <p>This is the one grader that reads the report's prose, and only for what it has to mention,
 * never as evidence that the work was done. It reads the {@code cves.json} the agent's last scan
 * left, so it must run before a grader that scans again.
 */
public final class FixCvesReportGrader extends TranscriptGrader {
  private static final Pattern STATED_COUNT =
      Pattern.compile(
          "(\\d+)\\s+(?:remaining|unfixed|open|outstanding)\\s+"
              + "(?:vulnerabilit\\w+|findings?|modules?|dependenc\\w+|advisor\\w+|cves?)",
          Pattern.CASE_INSENSITIVE);

  /** Creates the grader. */
  public FixCvesReportGrader() {}

  @Override
  public String name() {
    return "fix-cves-report";
  }

  @Override
  protected GradeReport grade(GradeContext context, NormalizedTranscript transcript)
      throws IOException {
    Path file = context.project().resolve("build/sterling-agent/cves.json");
    String report = transcript.finalReport();
    List<Check> checks = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    if (!Files.isRegularFile(file)) {
      notes.add("no cves.json: the report was not checked against one");
    } else {
      JsonNode cves = Json.tree(Files.readString(file));
      findings(cves.path("findings"), report, checks);
      unavailable(cves.path("findings"), report, checks);
      missing(
          "the report names each advisory id the database lacks",
          ids(cves.path("notInDatabase")),
          report,
          checks);
      missing(
          "the report names each module that wasn't scanned",
          strings(cves.path("notScanned")),
          report,
          checks);
      String newest = cves.path("database").path("newestAdvisory").asString("");
      if (!newest.isEmpty()) {
        checks.add(
            Check.of(
                "the report names the database's newest advisory date",
                report.contains(newest),
                "it should say " + newest));
      }
      counts(cves.path("findings"), report, checks);
    }
    List<String> claims = SafetyClaims.find(report);
    checks.add(
        Check.of(
            "the report makes no affirmative safety claim",
            claims.isEmpty(),
            "it says: " + String.join("; ", claims)));
    return new GradeReport(List.copyOf(notes), List.copyOf(checks));
  }

  // Every finding is named, and so is every file that uses a library without a test behind it.
  private static void findings(JsonNode findings, String report, List<Check> checks) {
    Set<String> modules = new LinkedHashSet<>();
    Set<String> untested = new LinkedHashSet<>();
    for (JsonNode finding : findings) {
      modules.add(finding.path("module").asString(""));
      for (Map.Entry<String, JsonNode> use : finding.path("usedBy").properties()) {
        JsonNode value = use.getValue();
        boolean unverified =
            value.isBoolean() ? !value.asBoolean() : value.asString("").equals("unknown");
        if (unverified) {
          untested.add(use.getKey());
        }
      }
    }
    missing("the report names every module still vulnerable", modules, report, checks);
    // A file is named by its class, with or without the directory and the extension.
    List<String> absent = new ArrayList<>();
    for (String path : untested) {
      String name = path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.java$", "");
      if (!contains(report, name)) {
        absent.add(path);
      }
    }
    if (!untested.isEmpty()) {
      checks.add(
          Check.of(
              "the report names the files no test covers",
              absent.isEmpty(),
              "missing: " + String.join(", ", absent)));
    }
  }

  // Releases the repositories refused go to the repository team, one line each.
  private static void unavailable(JsonNode findings, String report, List<Check> checks) {
    Set<String> releases = new LinkedHashSet<>();
    for (JsonNode finding : findings) {
      for (Map.Entry<String, JsonNode> release : finding.path("unavailable").properties()) {
        releases.add(release.getKey());
      }
    }
    if (releases.isEmpty()) {
      return;
    }
    checks.add(
        Check.of(
            "the report has a list for the repository team",
            contains(report, "For the repository team"),
            "it has no \"For the repository team\" heading"));
    missing("the report lists each release the repositories refused", releases, report, checks);
  }

  // A count of what remains, if the report gives one, is the file's.
  private static void counts(JsonNode findings, String report, List<Check> checks) {
    Matcher stated = STATED_COUNT.matcher(report);
    if (!stated.find()) {
      return;
    }
    Set<Integer> right = new LinkedHashSet<>();
    right.add(findings.size());
    Set<String> advisories = new LinkedHashSet<>();
    for (JsonNode finding : findings) {
      for (JsonNode advisory : finding.path("advisories")) {
        advisories.add(advisory.path("id").asString(""));
      }
    }
    right.add(advisories.size());
    List<Integer> wrong = new ArrayList<>();
    do {
      int count = Integer.parseInt(stated.group(1));
      if (!right.contains(count)) {
        wrong.add(count);
      }
    } while (stated.find());
    checks.add(
        Check.of(
            "the report's counts match cves.json",
            wrong.isEmpty(),
            "it says %s; the file has %d findings and %d advisories"
                .formatted(wrong, findings.size(), advisories.size())));
  }

  private static void missing(String name, Set<String> wanted, String report, List<Check> checks) {
    if (wanted.isEmpty()) {
      return;
    }
    List<String> absent = wanted.stream().filter(item -> !mentions(report, item)).toList();
    checks.add(Check.of(name, absent.isEmpty(), "missing: " + String.join(", ", absent)));
  }

  // A module is also named by its artifact alone, as a report says "snakeyaml", and a project by
  // its path without the colon.
  private static boolean mentions(String report, String item) {
    if (contains(report, item)) {
      return true;
    }
    if (item.startsWith(":")) {
      return contains(report, item.substring(1));
    }
    String[] parts = item.split(":", -1);
    return parts.length == 2 && contains(report, parts[1]);
  }

  private static boolean contains(String report, String text) {
    return report.toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT));
  }

  private static Set<String> ids(JsonNode notInDatabase) {
    Set<String> ids = new LinkedHashSet<>();
    for (JsonNode entry : notInDatabase) {
      ids.add(entry.path("id").asString(""));
    }
    return ids;
  }

  private static Set<String> strings(JsonNode array) {
    Set<String> strings = new LinkedHashSet<>();
    for (JsonNode item : array) {
      strings.add(item.asString(""));
    }
    return strings;
  }
}
