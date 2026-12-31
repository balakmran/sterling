package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Which compile findings are on new code, which would fail, and how they're printed. */
class CompileNewCodeTest {
  // An error that Error Prone leaves off by default.
  private static final String OFF_ERROR = "BanSerializableRead";
  private static final File REPO = new File("/repo").getAbsoluteFile();
  private static final File MODULE = new File(REPO, "core");

  // Line 5 changed, and lines were deleted between 8 and 9.
  private static final CompileNewCode NEW_CODE =
      new CompileNewCode(
          new ChangedLines.Result(
              "1a2b3c4d5e6f",
              REPO,
              Map.of("core/A.java", new TreeSet<>(List.of(5))),
              Map.of("core/A.java", new TreeSet<>(List.of(8, 9))),
              Map.of()),
          MODULE);

  private static FileFinding finding(@Nullable String file, @Nullable Integer line, String text) {
    return new FileFinding("NullAway", "NullAway", "warning", file, line, text, ":compileJava");
  }

  private static FileFinding ofTool(String tool, @Nullable String rule, String severity) {
    return new FileFinding(tool, rule, severity, "A.java", 5, "m", ":compileJava");
  }

  @Test
  void aFindingIsNewOnAChangedLineOrBesideADeletion() {
    assertThat(NEW_CODE.isNew(finding("A.java", 5, "m"))).isTrue();
    assertThat(NEW_CODE.isNew(finding("A.java", 8, "m"))).isTrue();
    assertThat(NEW_CODE.isNew(finding("A.java", 9, "m"))).isTrue();
    assertThat(NEW_CODE.isNew(finding("A.java", 6, "m"))).isFalse();
    assertThat(NEW_CODE.isNew(finding("B.java", 5, "m"))).isFalse();
    assertThat(NEW_CODE.isNew(finding("A.java", null, "m"))).isFalse();
  }

  @Test
  void aFindingIsNewWhenItsMessageNamesAChangedLine() {
    String fields =
        "initializer does not guarantee @NonNull fields a (line 2), b (line %s) are set";

    assertThat(NEW_CODE.isNew(finding("A.java", 1, fields.formatted("5")))).isTrue();
    assertThat(NEW_CODE.isNew(finding("A.java", 1, fields.formatted("6")))).isFalse();
    assertThat(NEW_CODE.isNew(finding("A.java", 1, fields.formatted("99999999999")))).isFalse();
  }

  @Test
  void aFieldNamedByItsAnnotationsLineIsNewWhenAnyLineOfItChanged(@TempDir Path repo)
      throws IOException {
    Files.writeString(
        repo.resolve("A.java"),
        "class A {\n  @Column(name = \"a\")\n  @Id\n  String a;\n  String b;\n  A() {}\n}\n");
    String message = "initializer does not guarantee @NonNull field a (line 2) is initialized";

    // The field is on lines 2 to 4.
    assertThat(changedAt(repo, 4).isNew(finding("A.java", 6, message))).isTrue();
    assertThat(changedAt(repo, 3).isNew(finding("A.java", 6, message))).isTrue();
    assertThat(changedAt(repo, 5).isNew(finding("A.java", 6, message))).isFalse();
    // Another tool's line isn't a field's.
    assertThat(
            changedAt(repo, 4)
                .isNew(
                    new FileFinding(
                        "javac", null, "warning", "A.java", 6, message, ":compileJava")))
        .isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "@NonNull field 'a' not initialized",
        "@NonNull static field 'a' not initialized",
        "assigning @Nullable expression to @NonNull field",
        "returning @Nullable expression from method with @NonNull return type",
        "method returns @Nullable, but superclass method p.B.a() returns @NonNull",
        "parameter a is @NonNull, but parameter in superclass method p.B.a(Object) is @Nullable",
      })
  void aFindingAboutADeclarationIsNewWhenAnyLineOfItChanged(String message, @TempDir Path repo)
      throws IOException {
    Files.writeString(
        repo.resolve("A.java"), "class A {\n  @Column\n  @Id\n  String a;\n  String b;\n}\n");
    FileFinding finding = finding("A.java", 4, message);

    assertThat(changedAt(repo, 2).isNew(finding)).isTrue();
    assertThat(changedAt(repo, 5).isNew(finding)).isFalse();
    assertThat(changedAt(repo, 2).isNew(finding("A.java", 4, "dereferenced expression a")))
        .isFalse();
  }

  @Test
  void aDeclarationInAFileThatIsGoneIsNotNew(@TempDir Path repo) throws IOException {
    // Resolved: on macOS the directory is behind a link, which only an existing file's path shows.
    Path real = repo.toRealPath();
    String message = "@NonNull field 'a' not initialized";

    assertThat(changedAt(real, 2).isNew(finding("A.java", 4, message))).isFalse();
  }

  private static CompileNewCode changedAt(Path repo, int line) {
    return new CompileNewCode(
        new ChangedLines.Result(
            "1a2b3c4d5e6f",
            repo.toFile(),
            Map.of("A.java", new TreeSet<>(List.of(line))),
            Map.of(),
            Map.of()),
        repo.toFile());
  }

  @Test
  void aFindingOutsideTheWorkTreeOrWithoutAFileCountsAsNew() {
    assertThat(NEW_CODE.isNew(finding("/elsewhere/A.java", 1, "m"))).isTrue();
    assertThat(NEW_CODE.isNew(finding(null, null, "m"))).isTrue();
  }

  @Test
  void aWarningFailsWhenItsCheckIsAnErrorByDefaultOrBySetting() {
    var standard =
        new CompileSeverity(false, List.of("-Xep:UnusedVariable:ERROR", "-Xep:DeadException:WARN"));

    assertThat(standard.fails(ofTool("ErrorProne", "SelfAssignment", "warning"), false)).isTrue();
    assertThat(standard.fails(ofTool("ErrorProne", "MissingOverride", "warning"), false)).isFalse();
    assertThat(standard.fails(ofTool("ErrorProne", "UnusedVariable", "warning"), false)).isTrue();
    assertThat(standard.fails(ofTool("ErrorProne", "DeadException", "warning"), false)).isFalse();
    assertThat(standard.fails(ofTool("ErrorProne", "OurOwnCheck", "warning"), false)).isTrue();
    assertThat(standard.fails(ofTool("NullAway", "NullAway", "warning"), false)).isTrue();
    assertThat(standard.fails(ofTool("NullAway", "RequireExplicitNullMarking", "warning"), false))
        .isTrue();
    assertThat(standard.fails(ofTool("javac", "removal", "warning"), false)).isFalse();
    assertThat(standard.fails(ofTool("javac", null, "warning"), false)).isFalse();
    assertThat(standard.fails(ofTool("javac", null, "error"), false)).isTrue();
  }

  @Test
  void whileWarningsAreErrorsEveryFindingFails() {
    var strict = new CompileSeverity(true, List.of());
    var standard = new CompileSeverity(false, List.of());
    var lenient =
        new CompileSeverity(false, List.of("-XepAllErrorsAsWarnings", "-Xep:NullAway:WARN"));

    assertThat(strict.fails(ofTool("javac", "removal", "warning"), false)).isTrue();
    assertThat(standard.fails(ofTool("javac", "removal", "warning"), true)).isTrue();
    assertThat(lenient.fails(ofTool("NullAway", "NullAway", "warning"), true)).isTrue();
    assertThat(lenient.fails(ofTool("NullAway", "NullAway", "warning"), false)).isFalse();
  }

  @Test
  void theLastFlagAboutACheckDecidesItsSeverity() {
    assertThat(isError("SelfAssignment", "-XepAllErrorsAsWarnings")).isFalse();
    assertThat(isError("SelfAssignment", "-XepAllErrorsAsWarnings", "-Xep:SelfAssignment"))
        .isTrue();
    assertThat(isError("SelfAssignment", "-Xep:SelfAssignment:ERROR", "-XepAllErrorsAsWarnings"))
        .isFalse();
    assertThat(isError("SelfAssignment", "-Xep:SelfAssignment:WARN", "-Xep:SelfAssignment:ERROR"))
        .isTrue();
    assertThat(isError("SelfAssignment", "-Xep:SelfAssignmentOther:WARN")).isTrue();
    // Of the checks it turns on, Error Prone reports even those that are errors as warnings.
    assertThat(isError("SelfAssignment", "-XepAllDisabledChecksAsWarnings")).isTrue();
    assertThat(Rules.offByDefault(OFF_ERROR) && Rules.errorByDefault(OFF_ERROR)).isTrue();
    assertThat(isError(OFF_ERROR, "-XepAllDisabledChecksAsWarnings")).isFalse();
    assertThat(isError(OFF_ERROR, "-Xep:" + OFF_ERROR)).isTrue();
  }

  @Test
  void whileErrorsAreWarningsOnlyWerrorOrANamedErrorCanFail() {
    String all = "-XepAllErrorsAsWarnings";
    var lenient = new CompileSeverity(false, List.of(all, "-Xep:NullAway:WARN"));

    assertThat(lenient.canFail(false)).isFalse();
    assertThat(lenient.canFail(true)).isTrue();
    assertThat(new CompileSeverity(true, List.of(all)).canFail(false)).isTrue();
    assertThat(new CompileSeverity(false, List.of(all, "-Xep:Foo:ERROR")).canFail(false)).isTrue();
    // Named, but demoted by a later flag.
    assertThat(new CompileSeverity(false, List.of("-Xep:Foo:ERROR", all)).canFail(false)).isFalse();
  }

  private static boolean isError(String check, String... flags) {
    return new CompileSeverity(false, List.of(flags)).isError(check);
  }

  @Test
  void demotingNamesEachErrorAndThenAllOfThem() {
    assertThat(
            DemotedErrors.arguments(
                List.of(
                    "-Xep:NullAway:ERROR",
                    "-Xep:SelfAssignment",
                    "-Xep:SystemOut:WARN",
                    "-Xep:MissingOverride",
                    "-Xep:DeadException:OFF",
                    "-XepOpt:NullAway:OnlyNullMarked=true")))
        .containsExactly(
            "-Xep:NullAway:WARN", "-Xep:SelfAssignment:WARN", "-XepAllErrorsAsWarnings");
    assertThat(DemotedErrors.arguments(List.of())).containsExactly("-XepAllErrorsAsWarnings");
  }

  @Test
  void aFindingPrintsItsPathFromTheRootAndItsRule() {
    assertThat(LintNewCodeTask.line(finding("A.java", 5, "m"), MODULE, REPO.toPath()))
        .isEqualTo("core/A.java:5 [NullAway:NullAway] m");
    assertThat(LintNewCodeTask.line(ofTool("javac", null, "warning"), MODULE, REPO.toPath()))
        .isEqualTo("core/A.java:5 [javac:warning] m");
    assertThat(LintNewCodeTask.line(finding(null, null, "m"), MODULE, REPO.toPath()))
        .isEqualTo("unknown [NullAway:NullAway] m");
  }

  @Test
  void aRowKeepsWhetherItsFindingIsNewAndReadsOneThatDoesntSay() {
    for (Boolean newCode : new Boolean[] {null, true, false}) {
      FileFinding finding = finding("A.java", 5, "m").judged("error", newCode);
      assertThat(FileFinding.fromRow(finding.toRow())).isEqualTo(finding);
    }
    assertThat(finding("A.java", 5, "m").toRow().split("\t")).hasSize(7);
  }

  @Test
  void aReportListsFiftyFindingsAndCountsTheRest() {
    List<String> lines = IntStream.range(0, 53).mapToObj(i -> "f" + i).toList();

    assertThat(NewCodeReport.lines(lines, "f.json"))
        .hasSize(51)
        .last()
        .isEqualTo("... and 3 more: f.json");
    assertThat(NewCodeReport.lines(lines.subList(0, 50), "f.json")).hasSize(50);
  }

  @Test
  void theSummaryCountsTheFindingsOnNewCodeAndElsewhere() {
    assertThat(NewCodeReport.summary("origin/main", "1a2b3c4d5e6f", 2, 310, "f.json"))
        .isEqualTo(
            "New code since origin/main (merge base 1a2b3c4): 2 findings. 310 elsewhere, in f.json");
    assertThat(NewCodeReport.summary("main", "1a2b3c4d5e6f", 0, 0, "f.json"))
        .isEqualTo("New code since main (merge base 1a2b3c4): no findings");
    assertThat(NewCodeReport.failure("main", 1))
        .isEqualTo("1 finding on code changed since main fails the gate. It is listed above.");
    assertThat(NewCodeReport.failure("main", 2))
        .isEqualTo("2 findings on code changed since main fail the gate. They are listed above.");
  }
}
