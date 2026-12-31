package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** Which compile findings the findings file marks stale. */
class FindingsTaskTest {
  private static final String LENIENT = CompileFindings.settings(true, false, false);
  private static final String STANDARD = CompileFindings.settings(false, false, false);
  private static final String STRICT = CompileFindings.settings(false, true, false);

  private static FileFinding finding(String tool, String severity) {
    return new FileFinding(tool, "X", severity, "A.java", 1, "m", ":compileJava");
  }

  @Test
  void anErrorMadeUnderStandardStaysFreshUnderStrict() {
    assertThat(FindingsTask.stale(finding("ErrorProne", "error"), STANDARD, STRICT)).isFalse();
    assertThat(FindingsTask.stale(finding("javac", "error"), STANDARD, STRICT)).isFalse();
    assertThat(FindingsTask.stale(finding("ErrorProne", "warning"), STANDARD, STRICT)).isTrue();
  }

  @Test
  void anErrorMadeUnderStrictMayHaveBeenAWarning() {
    assertThat(FindingsTask.stale(finding("ErrorProne", "error"), STRICT, STANDARD)).isTrue();
    assertThat(FindingsTask.stale(finding("javac", "error"), STRICT, LENIENT)).isTrue();
  }

  @Test
  void errorsAsWarningsLeavesJavacAlone() {
    assertThat(FindingsTask.stale(finding("javac", "warning"), LENIENT, STANDARD)).isFalse();
    assertThat(FindingsTask.stale(finding("javac", "error"), STANDARD, LENIENT)).isFalse();
    assertThat(FindingsTask.stale(finding("NullAway", "warning"), LENIENT, STANDARD)).isTrue();
    assertThat(FindingsTask.stale(finding("NullAway", "warning"), STANDARD, LENIENT)).isFalse();
    assertThat(FindingsTask.stale(finding("NullAway", "error"), STANDARD, LENIENT)).isTrue();
  }

  private static final String NEW_CODE = CompileFindings.settings(false, false, true);

  @Test
  void onceTheNewCodeGateIsOffADemotedErrorMayBeOneAgain() {
    assertThat(FindingsTask.stale(finding("ErrorProne", "warning"), NEW_CODE, STANDARD)).isTrue();
    assertThat(FindingsTask.stale(finding("NullAway", "warning"), NEW_CODE, STANDARD)).isTrue();
    // A real compile error, and a javac warning, which was never demoted.
    assertThat(FindingsTask.stale(finding("javac", "error"), NEW_CODE, STANDARD)).isFalse();
    assertThat(FindingsTask.stale(finding("javac", "warning"), NEW_CODE, STANDARD)).isFalse();
    assertThat(FindingsTask.stale(finding("javac", "warning"), NEW_CODE, STRICT)).isTrue();
    assertThat(
            FindingsTask.stale(finding("javac", "warning"), NEW_CODE + ",ownWerror=true", STANDARD))
        .isTrue();
    assertThat(FindingsTask.stale(finding("ErrorProne", "warning"), NEW_CODE, LENIENT)).isFalse();
  }

  @Test
  void onceTheNewCodeGateIsOnAnErrorOnAnOldLineMayBeAWarning() {
    FileFinding old = finding("ErrorProne", "error").judged("error", false);
    FileFinding fresh = finding("ErrorProne", "error").judged("error", true);

    assertThat(FindingsTask.stale(old, STANDARD, NEW_CODE)).isTrue();
    assertThat(FindingsTask.stale(fresh, STANDARD, NEW_CODE)).isFalse();
    assertThat(FindingsTask.stale(old.judged("warning", false), STANDARD, NEW_CODE)).isFalse();
    assertThat(FindingsTask.stale(fresh, STRICT, NEW_CODE)).isTrue();
    assertThat(FindingsTask.stale(old, NEW_CODE, NEW_CODE)).isFalse();
  }

  @Test
  void aFindingJudgedOnNewCodeIsAnErrorOnlyThere() {
    var severity = new CompileSeverity(false, List.of());
    var changed =
        new ChangedLines.Result(
            "1a2b3c4d", new File("/repo"), Map.of("A.java", lines(1)), Map.of(), Map.of());
    var newCode = new CompileNewCode(changed, new File("/repo"));
    var noChange =
        new CompileNewCode(
            new ChangedLines.Result("1a2b3c4d", new File("/repo"), Map.of(), Map.of(), Map.of()),
            new File("/repo"));

    assertThat(FindingsTask.judged(finding("NullAway", "warning"), severity, NEW_CODE, newCode))
        .isEqualTo(finding("NullAway", "warning").judged("error", true));
    assertThat(FindingsTask.judged(finding("NullAway", "warning"), severity, NEW_CODE, noChange))
        .isEqualTo(finding("NullAway", "warning").judged("warning", false));
    assertThat(FindingsTask.judged(finding("javac", "warning"), severity, NEW_CODE, newCode))
        .isEqualTo(finding("javac", "warning").judged("warning", true));
    // A compile error fails the build wherever it is.
    assertThat(FindingsTask.judged(finding("javac", "error"), severity, NEW_CODE, noChange))
        .isEqualTo(finding("javac", "error").judged("error", false));
    // Without git, what fails without the setting.
    assertThat(FindingsTask.judged(finding("NullAway", "warning"), severity, NEW_CODE, null))
        .isEqualTo(finding("NullAway", "warning").judged("error", null));
  }

  private static SortedSet<Integer> lines(int line) {
    return new TreeSet<>(Set.of(line));
  }

  @Test
  void theSameOrUnrecordedSettingsAreNeverStale() {
    assertThat(FindingsTask.stale(finding("ErrorProne", "warning"), STRICT, STRICT)).isFalse();
    assertThat(FindingsTask.stale(finding("ErrorProne", "warning"), "", STRICT)).isFalse();
  }
}
