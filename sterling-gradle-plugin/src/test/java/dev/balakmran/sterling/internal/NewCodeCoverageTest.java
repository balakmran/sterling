package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

class NewCodeCoverageTest {
  // Lines: 3 is covered, 4 misses 2 of 3 instructions and 1 of 2 branches, 5 is fully missed,
  // 9 is outside the change.
  private static final String REPORT =
      """
      <package name="app">
        <sourcefile name="Calc.java">
          <line nr="3" mi="0" ci="3" mb="0" cb="0"/>
          <line nr="4" mi="2" ci="1" mb="1" cb="1"/>
          <line nr="5" mi="4" ci="0" mb="0" cb="0"/>
          <line nr="9" mi="7" ci="0" mb="2" cb="0"/>
        </sourcefile>
      </package>
      <package name="">
        <sourcefile name="Root.java">
          <line nr="1" mi="1" ci="0" mb="0" cb="0"/>
        </sourcefile>
      </package>
      """;

  @TempDir Path dir;

  private Element report(String body) throws IOException {
    File xml = dir.resolve("jacocoTestReport.xml").toFile();
    Files.writeString(
        xml.toPath(),
        """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
        <report name="consumer">%s</report>
        """
            .formatted(body));
    return Xml.parseReport(xml, "JaCoCo").getDocumentElement();
  }

  private static Map<String, SortedSet<Integer>> changed(String path, Integer... lines) {
    return Map.of(path, new TreeSet<>(List.of(lines)));
  }

  @Test
  void sumsInstructionsAndBranchesOnTheChangedLinesOnly() throws IOException {
    var result =
        NewCodeCoverage.measure(
            report(REPORT),
            changed("src/main/java/app/Calc.java", 3, 4, 5),
            path -> "src/main/java/" + path);

    assertThat(result.totalInstructions()).isEqualTo(10);
    assertThat(result.coveredInstructions()).isEqualTo(4);
    assertThat(result.totalBranches()).isEqualTo(2);
    assertThat(result.coveredBranches()).isEqualTo(1);
    assertThat(result.instructionPercent()).isEqualByComparingTo(new BigDecimal("40.0"));
    assertThat(result.branchPercent()).isEqualByComparingTo(new BigDecimal("50.0"));
    assertThat(result.uncovered())
        .extracting(
            NewCodeCoverage.Uncovered::line,
            NewCodeCoverage.Uncovered::missedInstructions,
            NewCodeCoverage.Uncovered::missedBranches,
            NewCodeCoverage.Uncovered::branches)
        .containsExactly(Tuple.tuple(4, 2L, 1L, 2L), Tuple.tuple(5, 4L, 0L, 0L));
  }

  @Test
  void aChangedLineWithoutCodeCountsForNothing() throws IOException {
    var result =
        NewCodeCoverage.measure(
            report(REPORT),
            changed("src/main/java/app/Calc.java", 1, 2, 6),
            path -> "src/main/java/" + path);

    assertThat(result.nothingToMeasure()).isTrue();
    assertThat(result.instructionPercent()).isNull();
    assertThat(result.instructionBelow(80)).isFalse();
    assertThat(result.branchBelow(70)).isFalse();
  }

  @Test
  void aFileTheRepositoryDoesntNameOrDidntChangeIsSkipped() throws IOException {
    var unknown = NewCodeCoverage.measure(report(REPORT), changed("x", 3), path -> null);
    var untouched =
        NewCodeCoverage.measure(
            report(REPORT),
            changed("src/main/java/Other.java", 3),
            path -> "src/main/java/" + path);

    assertThat(unknown.nothingToMeasure()).isTrue();
    assertThat(untouched.nothingToMeasure()).isTrue();
  }

  @Test
  void aClassInTheDefaultPackageUsesItsFileNameAlone() throws IOException {
    var result =
        NewCodeCoverage.measure(
            report(REPORT), changed("src/main/java/Root.java", 1), path -> "src/main/java/" + path);

    assertThat(result.totalInstructions()).isEqualTo(1);
    assertThat(result.uncovered())
        .singleElement()
        .extracting("path")
        .isEqualTo("src/main/java/Root.java");
  }

  @Test
  void aThresholdIsMissedByTheRoundedDownShare() throws IOException {
    // 2 of 3 instructions is 66.6%, never rounded up to 67.
    var result =
        NewCodeCoverage.measure(
            report(
                "<package name=\"a\"><sourcefile name=\"B.java\">"
                    + "<line nr=\"1\" mi=\"1\" ci=\"2\" mb=\"0\" cb=\"0\"/></sourcefile></package>"),
            changed("B.java", 1),
            path -> "B.java");

    assertThat(result.instructionPercent()).isEqualByComparingTo(new BigDecimal("66.6"));
    assertThat(result.instructionBelow(67)).isTrue();
    assertThat(result.instructionBelow(66)).isFalse();
  }

  @Test
  void aPercentageOfHugeCountsDoesNotOverflow() {
    assertThat(NewCodeCoverage.Result.percent(Long.MAX_VALUE, Long.MAX_VALUE))
        .isEqualByComparingTo("100");
    assertThat(NewCodeCoverage.Result.percent(Long.MAX_VALUE / 3, Long.MAX_VALUE))
        .isEqualByComparingTo("33.3");
    assertThat(NewCodeCoverage.Result.percent(0, 0)).isNull();
  }
}
