package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

class CoverageNewCodeTaskTest {
  private static final String TITLE = "New code since main (merge base 1a2b3c4)";

  private static NewCodeCoverage.Result missed(int lines, long branchesMissed) {
    List<NewCodeCoverage.Uncovered> uncovered = new ArrayList<>();
    for (int line = 1; line <= lines; line++) {
      uncovered.add(new NewCodeCoverage.Uncovered("Foo.java", line, 2, branchesMissed, 2));
    }
    return new NewCodeCoverage.Result(0, lines * 2L, 0, 2L * lines, uncovered);
  }

  @Test
  void theMeasurementsComeFirstThenTheUncoveredLines() {
    var result = missed(2, 1);

    List<String> lines =
        CoverageNewCodeTask.failureLines(TITLE, result, 80, 70, true, true, line -> "src/Foo.java");

    assertThat(lines)
        .containsExactly(
            TITLE + " is below the thresholds:",
            "  instruction: 0.0% (0 of 4; below minimum 80%)",
            "  branch: 0.0% (0 of 4; below minimum 70%)",
            "src/Foo.java:1 [JaCoCo:INSTRUCTION] new line not covered",
            "src/Foo.java:1 [JaCoCo:BRANCH] new line: 1 of 2 branches missed",
            "src/Foo.java:2 [JaCoCo:INSTRUCTION] new line not covered",
            "src/Foo.java:2 [JaCoCo:BRANCH] new line: 1 of 2 branches missed");
  }

  @Test
  void onlyTheCounterBelowItsThresholdListsLines() {
    List<String> lines =
        CoverageNewCodeTask.failureLines(
            TITLE, missed(1, 1), 0, 70, false, true, line -> "src/Foo.java");

    assertThat(lines)
        .anyMatch(line -> line.contains("[JaCoCo:BRANCH]"))
        .noneMatch(line -> line.contains("[JaCoCo:INSTRUCTION]"));
  }

  @Test
  void atMostFiftyLinesAreListedAndTheRestCounted() {
    List<String> lines =
        CoverageNewCodeTask.failureLines(
            TITLE, missed(53, 0), 80, 70, true, false, line -> "src/Foo.java");

    assertThat(lines.stream().filter(line -> line.contains("[JaCoCo:INSTRUCTION]"))).hasSize(50);
    assertThat(lines).last().isEqualTo("... and 3 more");
  }

  @Test
  void fileFindingsListEveryUncoveredLineAfterTheMeasurements() {
    List<FileFinding> findings =
        CoverageNewCodeTask.fileFindings(
            TITLE, missed(53, 1), 80, 70, true, true, line -> "src/Foo.java", ":stlCovNewCode");

    assertThat(findings).hasSize(2 + 2 * 53);
    assertThat(findings.subList(0, 3))
        .containsExactly(
            new FileFinding(
                "JaCoCo",
                "INSTRUCTION",
                "error",
                null,
                null,
                TITLE + ": instruction 0.0% (below minimum 80%)",
                ":stlCovNewCode",
                true),
            new FileFinding(
                "JaCoCo",
                "BRANCH",
                "error",
                null,
                null,
                TITLE + ": branch 0.0% (below minimum 70%)",
                ":stlCovNewCode",
                true),
            new FileFinding(
                "JaCoCo",
                "INSTRUCTION",
                "error",
                "src/Foo.java",
                1,
                "new line not covered",
                ":stlCovNewCode",
                true));
    assertThat(findings)
        .contains(
            new FileFinding(
                "JaCoCo",
                "BRANCH",
                "error",
                "src/Foo.java",
                53,
                "new line: 1 of 2 branches missed",
                ":stlCovNewCode",
                true));
  }

  // A report's root with only its project-wide instruction counter.
  private static Element report(long missed, long covered) throws Exception {
    return DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(
            new InputSource(
                new StringReader(
                    "<report name=\"app\"><counter type=\"INSTRUCTION\" missed=\""
                        + missed
                        + "\" covered=\""
                        + covered
                        + "\"/></report>")))
        .getDocumentElement();
  }

  @Test
  void theFloorRoundsDownSoJustUnderItIsBelow() throws Exception {
    CoverageNewCodeTask.Floor floor = CoverageNewCodeTask.Floor.of(report(2001, 7999), 80);

    assertThat(floor).isNotNull();
    assertThat(floor.below()).isTrue();
    assertThat(floor.line())
        .isEqualTo("Whole project: instruction 79.9% (7999 of 10000; below floor 80%)");
    assertThat(floor.message())
        .isEqualTo(
            "The whole project's instruction coverage, 79.9%, is below"
                + " coverage.instructionFloor, 80%.");
  }

  @Test
  void theFloorIsMetAtExactlyItsValue() throws Exception {
    CoverageNewCodeTask.Floor floor = CoverageNewCodeTask.Floor.of(report(1, 3), 75);

    assertThat(floor).isNotNull();
    assertThat(floor.below()).isFalse();
    assertThat(floor.line())
        .isEqualTo("Whole project: instruction 75.0% (3 of 4; meets floor 75%)");
  }

  @Test
  void noFloorOrNoInstructionsMeansNothingToCheck() throws Exception {
    assertThat(CoverageNewCodeTask.Floor.of(report(1, 3), null)).isNull();
    assertThat(CoverageNewCodeTask.Floor.of(report(0, 0), 50)).isNull();
  }
}
