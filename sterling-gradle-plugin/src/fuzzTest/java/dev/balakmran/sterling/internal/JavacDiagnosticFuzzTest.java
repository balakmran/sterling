package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;

/**
 * Reads arbitrary compiler output. Whatever javac, a check or an annotation processor prints must
 * not fail the build, and a diagnostic that {@link JavacDiagnostic} misses is a finding the gate
 * never reports.
 *
 * <p>An input is one printed line, which is also tried as the message of a real diagnostic.
 */
class JavacDiagnosticFuzzTest {
  private static final String START = "src/A.java:7: error: ";

  @FuzzTest
  void everyDiagnosticIsReadWholeAndNoOtherLineFails(FuzzedDataProvider data) {
    // The compiler's output is split at these before it's read.
    String text =
        new String(data.consumeRemainingAsBytes(), StandardCharsets.UTF_8)
            .replace('\r', ' ')
            .replace('\n', ' ');

    JavacDiagnostic.parse(text)
        .ifPresent(found -> {
          assertThat(text).startsWith(found.path() + ":").endsWith(rest(found));
          assertKept(found);
        });

    var diagnostic = JavacDiagnostic.parse(START + text);
    assertThat(diagnostic).isPresent();
    var found = diagnostic.get();
    assertThat(found.path()).isEqualTo("src/A.java");
    assertThat(found.line()).isEqualTo(7);
    assertThat(found.error()).isTrue();
    assertThat(rest(found)).isEqualTo(text);
    assertKept(found);
  }

  private static String rest(JavacDiagnostic diagnostic) {
    return diagnostic.key() == null
        ? diagnostic.message()
        : "[" + diagnostic.key() + "] " + diagnostic.message();
  }

  // Findings are kept between tasks as one row each, and read back to write the findings file.
  private static void assertKept(JavacDiagnostic diagnostic) {
    var finding =
        new FileFinding(
            diagnostic.tool(),
            diagnostic.key(),
            "error",
            diagnostic.path(),
            diagnostic.line(),
            diagnostic.message(),
            ":compileJava");
    assertThat(finding.toRow().lines()).hasSize(1);
    assertThat(FileFinding.fromRow(finding.toRow())).isEqualTo(finding);
  }
}
