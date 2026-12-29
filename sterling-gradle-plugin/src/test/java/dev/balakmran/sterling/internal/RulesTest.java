package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The tables Sterling's build makes from the pinned Error Prone and SpotBugs. */
class RulesTest {
  private static final Pattern CHECK =
      Pattern.compile("[A-Za-z][A-Za-z0-9_]*\\t(ERROR|WARNING)\\t(ON|OFF)\\t(https://\\S+)?");

  @Test
  void errorPronesOwnSeverityDecidesWhetherACheckIsAnError() {
    assertThat(Rules.errorByDefault("SelfAssignment")).isTrue();
    assertThat(Rules.errorByDefault("UnusedVariable")).isFalse();
    // Off by default: one a warning, one a suggestion.
    assertThat(Rules.errorByDefault("SystemOut")).isFalse();
    assertThat(Rules.errorByDefault("AnnotationPosition")).isFalse();
  }

  @Test
  void theTablesHaveEveryRuleWithAPageOrNone() throws IOException {
    List<String> checks = table("error-prone-checks.tsv");
    assertThat(checks).hasSizeGreaterThan(500).allMatch(CHECK.asMatchPredicate());
    assertThat(checks)
        .anyMatch(line -> line.contains("\tERROR\tON\t"))
        .anyMatch(line -> line.contains("\tERROR\tOFF\t"));
    assertThat(table("spotbugs-patterns.txt"))
        .hasSizeGreaterThan(400)
        .allMatch(line -> line.matches("[A-Za-z0-9_]+"));
  }

  private static List<String> table(String name) throws IOException {
    try (InputStream in =
        Objects.requireNonNull(
            RulesTest.class.getResourceAsStream("/dev/balakmran/sterling/" + name))) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
    }
  }

  @Test
  void aCheckThatIsntListedCountsAsAnError() {
    assertThat(Rules.errorByDefault("OurOwnCheck")).isTrue();
  }

  @Test
  void eachToolsRulesLinkToItsOwnDocs() {
    assertThat(Rules.helpUri("ErrorProne", "SelfAssignment"))
        .isEqualTo("https://errorprone.info/bugpattern/SelfAssignment");
    assertThat(Rules.helpUri("ErrorProne", "MissingSummary"))
        .startsWith("https://google.github.io/styleguide/javaguide.html#");
    assertThat(Rules.helpUri("NullAway", "NullAway"))
        .isEqualTo("https://github.com/apache/nullaway/wiki/Error-Messages");
    assertThat(Rules.helpUri("SpotBugs", "NP_ALWAYS_NULL"))
        .isEqualTo("https://spotbugs.readthedocs.io/en/latest/bugDescriptions.html#np-always-null");
  }

  @Test
  void aRuleWithoutAPageHasNoLink() {
    assertThat(Rules.helpUri("ErrorProne", "CompileTimeConstant")).isNull();
    assertThat(Rules.helpUri("ErrorProne", "OurOwnCheck")).isNull();
    assertThat(Rules.helpUri("NullAway", "RequireExplicitNullMarking")).isNull();
    assertThat(Rules.helpUri("SpotBugs", "BC_IMPOSSIBLE_CAST_PRIMITIVE_ARRAY")).isNull();
    assertThat(Rules.helpUri("SpotBugs", "OUR_PATTERN")).isNull();
    assertThat(Rules.helpUri("javac", "removal")).isNull();
    assertThat(Rules.helpUri("javac", null)).isNull();
    assertThat(Rules.helpUri("JaCoCo", "INSTRUCTION")).isNull();
  }
}
