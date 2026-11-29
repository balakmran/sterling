package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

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
}
