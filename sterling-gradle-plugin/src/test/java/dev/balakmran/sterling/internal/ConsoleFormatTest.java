package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import tools.jackson.databind.json.JsonMapper;

/**
 * Console format 1, which {@code stlInfo --json} names as {@code consoleFormat}: every SpotBugs,
 * coverage and new-code finding line is {@code <path>[:<line>] [<Tool>:<Rule>] <message>}, and no
 * other line Sterling prints looks like one.
 */
class ConsoleFormatTest {
  /** The grammar, as {@code docs/tools.md} states it. */
  static final Pattern FINDING =
      Pattern.compile(
          "(?<path>\\S(?:.*?\\S)?)(?::(?<line>[1-9][0-9]*))? "
              + "\\[(?<tool>SpotBugs|JaCoCo|ErrorProne|NullAway|javac):(?<rule>[\\w$.-]+)] (?<message>\\S.*)");

  private static final Pattern LOOKS_LIKE_A_FINDING =
      Pattern.compile(" \\[(SpotBugs|JaCoCo|ErrorProne|NullAway|javac):");

  @TempDir Path dir;

  @Test
  void spotbugsLinesFollowTheGrammarWithOrWithoutASourceFileLineOrMessage() throws IOException {
    String bugs =
        bug("NP_ALWAYS_NULL", "<SourceLine classname=\"a.B\" start=\"7\" sourcepath=\"a/B.java\"/>")
            + bug("SE_BAD_FIELD", "<SourceLine classname=\"a.B\" sourcepath=\"a/B.java\"/>")
            + bug("UUF_UNUSED_FIELD", "<SourceLine classname=\"a.B\" start=\"3\"/>")
            + bug("DM_EXIT", "")
            + "<BugInstance type=\"EI_EXPOSE_REP\"><Class classname=\"a.C\"/></BugInstance>";

    List<String> lines =
        SpotbugsSummaryTask.render(spotbugs(bugs), path -> "src/main/java/" + path, "main.html");

    assertFindingLines(lines, 5);
    assertThat(lines)
        .contains(
            "src/main/java/a/B.java:7 [SpotBugs:NP_ALWAYS_NULL] Bad",
            "src/main/java/a/B.java [SpotBugs:SE_BAD_FIELD] Bad",
            "a.B:3 [SpotBugs:UUF_UNUSED_FIELD] Bad",
            "a.B [SpotBugs:DM_EXIT] Bad",
            "a.C [SpotBugs:EI_EXPOSE_REP] EI_EXPOSE_REP");
  }

  @Test
  void compileFindingsOnNewCodeFollowTheGrammar() {
    List<String> lines = new ArrayList<>();
    for (var rule : List.of("ErrorProne:SelfAssignment", "NullAway:NullAway", "javac:dep-ann")) {
      String[] code = rule.split(":", 2);
      lines.add(
          LintNewCodeTask.line(
              new FileFinding(code[0], code[1], "warning", "A.java", 5, "m", ":compileJava"),
              dir.toFile(),
              dir));
    }
    lines.add(
        LintNewCodeTask.line(
            new FileFinding("javac", null, "warning", "A.java", 5, "m", ":compileJava"),
            dir.toFile(),
            dir));
    lines.add(NewCodeReport.summary("main", "1a2b3c4d5e6f", 4, 2, "build/sterling/findings.json"));

    assertFindingLines(lines, 4);
  }

  @Test
  void theLineAfterFiftySpotbugsFindingsIsntAFinding() throws IOException {
    StringBuilder bugs = new StringBuilder();
    for (int i = 1; i <= SpotbugsSummaryTask.LIMIT + 1; i++) {
      bugs.append(
          bug("NP_ALWAYS_NULL", "<SourceLine start=\"" + i + "\" sourcepath=\"a/B.java\"/>"));
    }

    List<String> lines =
        SpotbugsSummaryTask.render(spotbugs(bugs.toString()), Function.identity(), "main.html");

    assertFindingLines(lines, SpotbugsSummaryTask.LIMIT);
  }

  @Test
  void coverageSummaryLinesFollowTheGrammar() throws IOException {
    Element report =
        jacoco(
            "<package name=\"a\"><sourcefile name=\"B.java\">"
                + "<counter type=\"INSTRUCTION\" missed=\"5\" covered=\"5\"/>"
                + "<counter type=\"BRANCH\" missed=\"3\" covered=\"1\"/></sourcefile></package>"
                + "<counter type=\"INSTRUCTION\" missed=\"5\" covered=\"5\"/>"
                + "<counter type=\"BRANCH\" missed=\"3\" covered=\"1\"/>");

    List<String> lines =
        CoverageSummaryTask.render(report, 80, 70, path -> "src/main/java/" + path);

    assertFindingLines(lines, 2);
  }

  @Test
  void newCodeCoverageLinesFollowTheGrammar() {
    List<NewCodeCoverage.Uncovered> uncovered = new ArrayList<>();
    for (int line = 1; line <= 60; line++) {
      uncovered.add(new NewCodeCoverage.Uncovered("B.java", line, 2, 1, 2));
    }
    var result = new NewCodeCoverage.Result(0, 120, 0, 120, uncovered);

    List<String> lines =
        CoverageNewCodeTask.failureLines(
            "New code since main", result, 80, 70, true, true, line -> "src/a/B.java");

    assertFindingLines(lines, 50);
  }

  // Exactly the lines that look like findings follow the grammar, and there are this many.
  private static void assertFindingLines(List<String> lines, int count) {
    List<String> findings =
        lines.stream().filter(line -> LOOKS_LIKE_A_FINDING.matcher(line).find()).toList();
    assertThat(findings).hasSize(count);
    assertThat(findings).allSatisfy(line -> assertThat(line).matches(FINDING));
    // A pull request annotation needs a source file, so only lines naming one must match.
    Pattern matcher = problemMatcher();
    assertThat(findings)
        .filteredOn(line -> line.matches("\\S+\\.java(:\\d+)? .*"))
        .allSatisfy(line -> assertThat(line).matches(matcher));
  }

  // The GitHub Actions problem matcher's pattern for console format 1, from the published file.
  private static Pattern problemMatcher() {
    try {
      String json =
          Files.readString(
              Path.of(System.getProperty("sterling.guide"), "sterling-problem-matcher.json"));
      return Pattern.compile(
          JsonMapper.builder()
              .build()
              .readTree(json)
              .at("/problemMatcher/1/pattern/0/regexp")
              .asString());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String bug(String type, String sourceLine) {
    return "<BugInstance type=\""
        + type
        + "\"><ShortMessage>Bad</ShortMessage><Class classname=\"a.B\">"
        + sourceLine
        + "</Class></BugInstance>";
  }

  private Element spotbugs(String bugs) throws IOException {
    File xml = dir.resolve("spotbugs.xml").toFile();
    Files.writeString(xml.toPath(), "<BugCollection>" + bugs + "</BugCollection>");
    return Xml.parseReport(xml, "SpotBugs").getDocumentElement();
  }

  private Element jacoco(String content) throws IOException {
    File xml = dir.resolve("jacoco.xml").toFile();
    Files.writeString(xml.toPath(), "<report name=\"r\">" + content + "</report>");
    return Xml.parseReport(xml, "JaCoCo").getDocumentElement();
  }
}
