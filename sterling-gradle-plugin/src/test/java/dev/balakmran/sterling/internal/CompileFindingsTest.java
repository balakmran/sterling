package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Reading javac's lines, class files and the kept findings. */
class CompileFindingsTest {
  @TempDir Path dir;

  @Test
  void aDiagnosticOnAWindowsPathKeepsItsDriveLetter() {
    var diagnostic =
        JavacDiagnostic.parse("C:\\work\\src\\A.java:12: error: [NullAway] deref of x")
            .orElseThrow();

    assertThat(diagnostic.path()).isEqualTo("C:\\work\\src\\A.java");
    assertThat(diagnostic.line()).isEqualTo(12);
    assertThat(diagnostic.error()).isTrue();
    assertThat(diagnostic.key()).isEqualTo("NullAway");
    assertThat(diagnostic.message()).isEqualTo("deref of x");
  }

  @Test
  void theToolComesFromTheKey() {
    assertThat(tool("/a/A.java:1: warning: [removal] old() is gone")).isEqualTo("javac");
    assertThat(tool("/a/A.java:1: warning: [this-escape] leaks")).isEqualTo("javac");
    assertThat(tool("/a/A.java:1: error: cannot find symbol")).isEqualTo("javac");
    assertThat(tool("/a/A.java:1: error: [NullAway] deref")).isEqualTo("NullAway");
    assertThat(tool("/a/A.java:1: error: [RequireExplicitNullMarking] mark it"))
        .isEqualTo("NullAway");
    assertThat(tool("/a/A.java:1: error: [DeadException] unthrown")).isEqualTo("ErrorProne");
  }

  private static String tool(String line) {
    return JavacDiagnostic.parse(line).orElseThrow().tool();
  }

  @Test
  void linesThatStartNoDiagnosticAreSkipped() {
    assertThat(JavacDiagnostic.parse("    Old.gone();")).isEmpty();
    assertThat(JavacDiagnostic.parse("error: warnings found and -Werror specified")).isEmpty();
    assertThat(JavacDiagnostic.parse("warning: [options] source value 8 is obsolete")).isEmpty();
  }

  @Test
  void aFindingSurvivesARowWithTabsAndNulls() {
    var finding =
        new FileFinding("javac", null, "error", "src/A.java", 3, "a\tb\\c\nd", ":compileJava");

    assertThat(FileFinding.fromRow(finding.toRow())).isEqualTo(finding);
    assertThat(finding.toRow()).doesNotContain("\n");
  }

  @Test
  void aClassFileNamesItsSourceInItsPackage() throws IOException {
    byte[] bytes;
    try (var in = CompileFindingsTest.class.getResourceAsStream("CompileFindingsTest.class")) {
      bytes = in.readAllBytes();
    }

    assertThat(ClassFiles.sourcePath(bytes))
        .contains("dev/balakmran/sterling/internal/CompileFindingsTest.java");
    assertThat(ClassFiles.sourcePath(new byte[] {1, 2, 3})).isEmpty();
  }

  @Test
  void aFailedCompilesFindingsReplaceOnlyTheirFilesFindings() throws IOException {
    FileFinding kept = new FileFinding("javac", "removal", "warning", "A.java", 1, "m", ":c");
    FileFinding replaced = new FileFinding("ErrorProne", "X", "warning", "B.java", 2, "m", ":c");
    FileFinding failed = new FileFinding("javac", null, "error", "B.java", 5, "missing", ":c");
    FileFinding.write(dir.resolve(CompileFindings.FINDINGS), List.of(kept, replaced));
    assertThat(CompileFindings.current(dir)).containsExactly(kept, replaced);

    Files.createDirectories(dir.resolve(CompileFindings.RUN));
    FileFinding.write(
        dir.resolve(CompileFindings.RUN).resolve(CompileFindings.DIAGNOSTICS), List.of(failed));

    assertThat(CompileFindings.current(dir)).containsExactlyInAnyOrder(kept, failed);
  }
}
