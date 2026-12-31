package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

/** Which of a SpotBugs report's findings are on new code. */
class SpotbugsNewCodeTest {
  // The class of every finding below, on lines 3 to 40.
  private static final String CLASS =
      "<Class classname=\"a.B\" primary=\"true\">" + line(3, 40) + "</Class>";

  @TempDir Path dir;

  @BeforeEach
  void aSource() throws IOException {
    Files.createDirectories(dir.resolve("src/a"));
    Files.writeString(dir.resolve("src/a/B.java"), "");
  }

  private static String line(int start, int end) {
    return "<SourceLine classname=\"a.B\" start=\"%d\" end=\"%d\" sourcepath=\"a/B.java\"/>"
        .formatted(start, end);
  }

  private static String method(int start, int end) {
    return "<Method classname=\"a.B\" name=\"m\" primary=\"true\">"
        + line(start, end)
        + "</Method>";
  }

  // Whether a finding with this content is new when the given lines of a/B.java changed.
  private boolean isNew(String content, Integer... changed) throws IOException {
    return isNew(
        content,
        changed.length == 0 ? Map.of() : Map.of("src/a/B.java", new TreeSet<>(List.of(changed))));
  }

  private boolean isNew(String content, Map<String, SortedSet<Integer>> changed)
      throws IOException {
    var lines = changed;
    var newCode =
        new SpotbugsNewCode(
            new ChangedLines.Result("1a2b3c4d", dir.toFile(), lines, Map.of(), Map.of()),
            List.of(dir.resolve("src").toFile()));
    return newCode.isNew(bug(content));
  }

  private Element bug(String content) throws IOException {
    Path xml = dir.resolve("report.xml");
    Files.writeString(
        xml,
        "<BugCollection><BugInstance type=\"X\">" + content + "</BugInstance></BugCollection>");
    return Xml.children(
            Xml.parseReport(xml.toFile(), "SpotBugs").getDocumentElement(), "BugInstance")
        .get(0);
  }

  @Test
  void aFindingsOwnLinesDecideNotOnlyTheOnePrinted() throws IOException {
    String own = CLASS + method(10, 20) + line(12, 12) + line(17, 18);

    assertThat(isNew(own, 12)).isTrue();
    assertThat(isNew(own, 18)).isTrue();
    assertThat(isNew(own, 15)).isFalse();
    assertThat(isNew(own)).isFalse();
  }

  @Test
  void withoutLinesOfItsOwnTheMethodDecides() throws IOException {
    assertThat(isNew(CLASS + method(10, 20), 15)).isTrue();
    assertThat(isNew(CLASS + method(10, 20), 21)).isFalse();
    // A line without a number, and one that's the whole class, say no more than the method.
    String vague = "<SourceLine classname=\"a.B\" sourcepath=\"a/B.java\"/>" + line(3, 40);
    assertThat(isNew(CLASS + method(10, 20) + vague, 21)).isFalse();
  }

  @Test
  void withoutAMethodTheClassDecides() throws IOException {
    String field = "<Field classname=\"a.B\" name=\"f\" primary=\"true\"/>";
    // The class of the field's type, whose lines are another file's.
    String type = "<Type descriptor=\"La/C;\">" + line(100, 200) + "</Type>";

    assertThat(isNew(CLASS + field + type, 39)).isTrue();
    assertThat(isNew(CLASS + field + type, 150)).isFalse();
    // Only a method the finding is about counts, not one it calls, which SpotBugs marks too.
    String called = method(10, 20).replace("<Method ", "<Method role=\"METHOD_CALLED\" ");
    assertThat(isNew(CLASS + called, 39)).isTrue();
  }

  @Test
  void withoutAnyLinesTheFileDecides() throws IOException {
    String noLines =
        "<Class classname=\"a.B\" primary=\"true\"><SourceLine sourcepath=\"a/B.java\"/></Class>";

    assertThat(isNew(noLines, 1)).isTrue();
    assertThat(isNew(noLines)).isFalse();
    // A file with a deletion only changed too.
    var deletion =
        new ChangedLines.Result(
            "1a2b3c4d",
            dir.toFile(),
            Map.of(),
            Map.of("src/a/B.java", new TreeSet<>(List.of(7))),
            Map.of());
    assertThat(
            new SpotbugsNewCode(deletion, List.of(dir.resolve("src").toFile())).isNew(bug(noLines)))
        .isTrue();
  }

  @Test
  void aFindingWithoutAKnownSourceCounts() throws IOException {
    assertThat(isNew("<Class classname=\"a.B\"/>")).isTrue();
    assertThat(isNew(CLASS.replace("a/B.java", "a/Gone.java"))).isTrue();
    // Lines elsewhere don't make it new when its own are known.
    assertThat(isNew(CLASS + line(12, 12) + line(1, 1).replace("a/B.java", "a/Gone.java")))
        .isFalse();
  }

  @Test
  void aReportsAnalysisErrorsAreCountedWithoutMissingClasses() throws IOException {
    Path xml = dir.resolve("errors.xml");
    Files.writeString(
        xml, "<BugCollection><Errors errors=\"2\" missingClasses=\"1\"/></BugCollection>");
    assertThat(
            SpotbugsReport.errors(Xml.parseReport(xml.toFile(), "SpotBugs").getDocumentElement()))
        .isEqualTo(2);
    Files.writeString(xml, "<BugCollection/>");
    assertThat(
            SpotbugsReport.errors(Xml.parseReport(xml.toFile(), "SpotBugs").getDocumentElement()))
        .isZero();
  }
}
