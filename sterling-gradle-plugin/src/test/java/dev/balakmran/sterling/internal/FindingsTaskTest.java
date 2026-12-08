package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Which compile findings the findings file marks stale. */
class FindingsTaskTest {
  private static final String LENIENT = CompileFindings.settings(true, false);
  private static final String STANDARD = CompileFindings.settings(false, false);
  private static final String STRICT = CompileFindings.settings(false, true);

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

  @Test
  void theSameOrUnrecordedSettingsAreNeverStale() {
    assertThat(FindingsTask.stale(finding("ErrorProne", "warning"), STRICT, STRICT)).isFalse();
    assertThat(FindingsTask.stale(finding("ErrorProne", "warning"), "", STRICT)).isFalse();
  }
}
