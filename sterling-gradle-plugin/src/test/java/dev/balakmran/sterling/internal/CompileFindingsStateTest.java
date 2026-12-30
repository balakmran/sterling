package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The state kept beside a compilation: what a compile starts and finishes with, and how a finished
 * one's diagnostics merge into the findings of the compiles before it.
 */
class CompileFindingsStateTest {
  @TempDir Path dir;

  private Path state;
  private Path classes;
  private Path run;
  private final Map<String, String> sources = new TreeMap<>();
  private long clock = 1_000;

  @BeforeEach
  void createDirectories() throws IOException {
    state = Files.createDirectories(dir.resolve("state"));
    classes = Files.createDirectories(dir.resolve("classes"));
    run = state.resolve(CompileFindings.RUN);
  }

  // --- Merging a compile's diagnostics ---

  @Test
  void theFirstCompileKeepsWhatItReportedAndRecordsItsClassesAndClasslessSources()
      throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    source("p/C.java", "// no classes");
    FileFinding inA = finding("src/p/A.java", 1);
    FileFinding inC = finding("src/p/C.java", 2);

    List<FileFinding> merged =
        compile("args-1", List.of("p/A", "p/B"), List.of(), List.of(inA, inC));

    assertThat(merged).containsExactlyInAnyOrder(inA, inC);
    assertThat(FileFinding.read(state.resolve(CompileFindings.FINDINGS)))
        .containsExactlyInAnyOrder(inA, inC);
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSES)))
        .isEqualTo("p/A.class\tsrc/p/A.java\np/B.class\tsrc/p/B.java\n");
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSLESS)))
        .isEqualTo("src/p/C.java\t" + ClassFiles.hash(dir.resolve("src/p/C.java")) + "\n");
    assertThat(Files.readString(state.resolve(CompileFindings.ARGUMENTS))).isEqualTo("args-1");
    assertThat(Files.readString(state.resolve(CompileFindings.SETTINGS))).isEqualTo("settings");
    assertThat(run).isEmptyDirectory();
  }

  @Test
  void aCompileOfOneSourceKeepsTheFindingsOfTheOthers() throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    source("p/C.java", "// no classes");
    FileFinding inA = finding("src/p/A.java", 1);
    FileFinding inB = finding("src/p/B.java", 2);
    FileFinding inC = finding("src/p/C.java", 3);
    compile("args", List.of("p/A", "p/B"), List.of(), List.of(inA, inB, inC));

    // Only A was recompiled, and it reports nothing now.
    List<FileFinding> merged = compile("args", List.of("p/A"), List.of(), List.of());

    assertThat(merged).containsExactlyInAnyOrder(inB, inC);
    assertThat(FileFinding.read(state.resolve(CompileFindings.FINDINGS)))
        .containsExactlyInAnyOrder(inB, inC);
  }

  @Test
  void aReportedFindingReplacesTheOldOnesOfItsFileOnly() throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    FileFinding oldInA = finding("src/p/A.java", 1);
    FileFinding oldInB = finding("src/p/B.java", 2);
    compile("args", List.of("p/A", "p/B"), List.of(), List.of(oldInA, oldInB));
    FileFinding newInB = finding("src/p/B.java", 7);

    // No class file was written, as when javac reports in a source it didn't rewrite.
    List<FileFinding> merged = compile("args", List.of(), List.of(), List.of(newInB));

    assertThat(merged).containsExactlyInAnyOrder(oldInA, newInB);
  }

  @Test
  void aDeletedClassFileReplacesTheFindingsOfItsSource() throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    FileFinding inA = finding("src/p/A.java", 1);
    FileFinding inB = finding("src/p/B.java", 2);
    compile("args", List.of("p/A", "p/B"), List.of(), List.of(inA, inB));

    List<FileFinding> merged = compile("args", List.of(), List.of("p/B"), List.of());

    assertThat(merged).containsExactly(inA);
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSES)))
        .isEqualTo("p/A.class\tsrc/p/A.java\n");
  }

  @Test
  void aSourceWithoutClassesIsReplacedOnlyWhenItsContentChanged() throws IOException {
    source("p/C.java", "// version one");
    FileFinding inC = finding("src/p/C.java", 1);
    compile("args", List.of(), List.of(), List.of(inC));

    assertThat(compile("args", List.of(), List.of(), List.of())).containsExactly(inC);

    Files.writeString(dir.resolve("src/p/C.java"), "// version two");

    assertThat(compile("args", List.of(), List.of(), List.of())).isEmpty();
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSLESS)))
        .isEqualTo("src/p/C.java\t" + ClassFiles.hash(dir.resolve("src/p/C.java")) + "\n");
  }

  @Test
  void findingsInASourceThatIsNoLongerCompiledAreDropped() throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    FileFinding inA = finding("src/p/A.java", 1);
    FileFinding inB = finding("src/p/B.java", 2);
    compile("args", List.of("p/A", "p/B"), List.of(), List.of(inA, inB));
    sources.remove("src/p/B.java");

    assertThat(compile("args", List.of(), List.of(), List.of())).containsExactly(inA);
  }

  @Test
  void aCompileWithOtherArgumentsReplacesEveryFinding() throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    compile(
        "lenient",
        List.of("p/A", "p/B"),
        List.of(),
        List.of(finding("src/p/A.java", 1), finding("src/p/B.java", 2)));
    FileFinding strict = finding("src/p/A.java", 9);

    assertThat(compile("strict", List.of(), List.of(), List.of(strict))).containsExactly(strict);
    assertThat(Files.readString(state.resolve(CompileFindings.ARGUMENTS))).isEqualTo("strict");
  }

  @Test
  void aClassFileThatWasThereBeforeAndNeverRecordedIsLookedUp() throws IOException {
    source("p/A.java", "class A {}");
    write("p/A");
    FileFinding inA = finding("src/p/A.java", 1);

    // The class file's stamp is the same before and after, but no compile recorded its source.
    List<FileFinding> merged = compile("args", List.of(), List.of(), List.of(inA));

    assertThat(merged).containsExactly(inA);
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSES)))
        .isEqualTo("p/A.class\tsrc/p/A.java\n");
  }

  @Test
  void aSourceInADirectoryOfAnotherPackageIsFoundByItsName() throws IOException {
    source("odd/A.java", "class A {}");
    FileFinding inA = finding("src/odd/A.java", 1);
    compile("args", List.of("p/A"), List.of(), List.of(inA));
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSES)))
        .isEqualTo("p/A.class\tsrc/odd/A.java\n");

    // Rewriting A's class file replaces A's findings, though no package path leads to it.
    assertThat(compile("args", List.of("p/A"), List.of(), List.of())).isEmpty();
  }

  @Test
  void aClassWhoseSourceNameIsAmbiguousReplacesEverySourceWithThatNameAndIsNotRecorded()
      throws IOException {
    source("x/A.java", "class A {}");
    source("y/A.java", "class A {}");
    source("y/B.java", "class B {}");
    FileFinding inX = finding("src/x/A.java", 1);
    FileFinding inY = finding("src/y/A.java", 2);
    FileFinding inB = finding("src/y/B.java", 3);
    compile("args", List.of("p/A", "p/B"), List.of(), List.of(inX, inY, inB));
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSES)))
        .isEqualTo("p/B.class\tsrc/y/B.java\n");

    assertThat(compile("args", List.of("p/A"), List.of(), List.of())).containsExactly(inB);
  }

  @Test
  void aClassWhoseSourceIsNotCompiledReplacesNothing() throws IOException {
    source("p/B.java", "class B {}");
    FileFinding inB = finding("src/p/B.java", 1);
    compile("args", List.of("p/B"), List.of(), List.of(inB));

    // Z.java is no source of this compilation, as with a source another task generated.
    assertThat(compile("args", List.of("p/Z"), List.of(), List.of())).containsExactly(inB);
    assertThat(Files.readString(state.resolve(CompileFindings.CLASSES)))
        .isEqualTo("p/B.class\tsrc/p/B.java\n");
  }

  // --- Starting and emptying a compile's directory ---

  @Test
  void aCompileStartsFromAnEmptyRunDirectoryHoldingItsOwnFiles() throws IOException {
    write("p/A");
    Files.createDirectories(run.resolve("old/deeper"));
    Files.writeString(run.resolve("old/deeper/stale.txt"), "stale");
    Files.writeString(run.resolve(CompileFindings.OWN_WERROR), "");

    CompileFindings.begin(run, classes, "hash", "settings", false);

    try (Stream<Path> files = Files.list(run)) {
      assertThat(files.map(file -> file.getFileName().toString()))
          .containsExactlyInAnyOrder(
              "diagnostics.tsv", "arguments.txt", "settings.txt", "before.tsv");
    }
    assertThat(Files.readString(run.resolve(CompileFindings.DIAGNOSTICS))).isEmpty();
    assertThat(Files.readString(run.resolve(CompileFindings.ARGUMENTS))).isEqualTo("hash");
    assertThat(Files.readString(run.resolve(CompileFindings.SETTINGS))).isEqualTo("settings");
    assertThat(ClassFiles.readMap(run.resolve(CompileFindings.BEFORE)))
        .containsOnlyKeys("p/A.class");
  }

  @Test
  void aCompileThatHadTheProjectsWerrorLeavesAMarker() throws IOException {
    CompileFindings.begin(run, classes, "hash", "settings", true);

    assertThat(run.resolve(CompileFindings.OWN_WERROR)).isRegularFile();
  }

  @Test
  void emptyingADirectoryDeletesNestedFilesAndKeepsTheDirectory() throws IOException {
    Path nested = Files.createDirectories(dir.resolve("emptied/a/b"));
    Files.writeString(nested.resolve("file.txt"), "x");
    Files.writeString(dir.resolve("emptied/top.txt"), "x");

    CompileFindings.deleteContents(dir.resolve("emptied"));
    CompileFindings.deleteContents(dir.resolve("never-existed"));

    assertThat(dir.resolve("emptied")).isEmptyDirectory();
    assertThat(dir.resolve("never-existed")).doesNotExist();
  }

  // --- What a finished or failed compile left ---

  @Test
  void theSettingsAreTheFailedCompilesWhenItLeftDiagnosticsAndTheLastOnesOtherwise()
      throws IOException {
    assertThat(CompileFindings.recordedSettings(state)).isEmpty();

    Files.writeString(state.resolve(CompileFindings.SETTINGS), "last");
    assertThat(CompileFindings.recordedSettings(state)).isEqualTo("last");

    Files.createDirectories(run);
    Files.writeString(run.resolve(CompileFindings.SETTINGS), "failed");
    assertThat(CompileFindings.recordedSettings(state)).isEqualTo("last");

    Files.writeString(run.resolve(CompileFindings.DIAGNOSTICS), "");
    assertThat(CompileFindings.recordedSettings(state)).isEqualTo("failed");
  }

  @Test
  void theSeveritySettingsAreWrittenAsOneString() {
    assertThat(CompileFindings.settings(true, false, false))
        .isEqualTo("errorsAsWarnings=true,warningsAsErrors=false");
    assertThat(CompileFindings.settings(false, true, false))
        .isEqualTo("errorsAsWarnings=false,warningsAsErrors=true");
    assertThat(CompileFindings.settings(false, true, true))
        .isEqualTo("errorsAsWarnings=false,warningsAsErrors=true,newCodeOnly=true");
  }

  @Test
  void aCompileJudgedLaterRecordsWarningsAndPassesAndKeepsThatItHadWerror() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    Files.writeString(dir.resolve("src/A.java"), "class A {}");
    compile.getOptions().setCompilerArgs(new ArrayList<>(List.of("-Werror")));
    new CompileFindings.Start(
            dir.toFile(),
            dir.toFile(),
            stateDirectory(project),
            project.provider(() -> true),
            project.provider(() -> CompileFindings.settings(false, true, true)),
            project.provider(() -> GeneratedPaths.DEFAULT))
        .execute(compile);
    FileFinding.write(run.resolve(CompileFindings.DIAGNOSTICS), List.of(finding("src/A.java", 1)));

    finish(project, true).execute(compile);

    assertThat(FileFinding.read(state.resolve(CompileFindings.FINDINGS))).hasSize(1);
    String recorded = CompileFindings.recordedSettings(state);
    assertThat(CompileFindings.newCodeOnly(recorded)).isTrue();
    assertThat(CompileFindings.ownWerror(recorded)).isTrue();
    assertThat(compile.getOptions().getCompilerArgs()).containsExactly("-Werror");
  }

  @Test
  void aWarningFailureCountsTheWarningsAndSaysWhatMadeThemFatal() {
    assertThat(CompileFindings.warningsFailMessage(1, true, "build/findings.json"))
        .isEqualTo(
            Troubleshooting.WARNINGS_FAIL.after(
                "Compilation reported 1 warning, and sterling.errorProne.warningsAsErrors is on."
                    + " They are listed above and in build/findings.json."));
    assertThat(CompileFindings.warningsFailMessage(3, false, "app/build/findings.json"))
        .isEqualTo(
            Troubleshooting.WARNINGS_FAIL.after(
                "Compilation reported 3 warnings, and its compiler arguments have -Werror."
                    + " They are listed above and in app/build/findings.json."));
  }

  // --- The actions around a compile task ---

  private Project project() {
    return ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
  }

  private JavaCompile compileTask(Project project) throws IOException {
    JavaCompile compile = project.getTasks().register("compileJava", JavaCompile.class).get();
    compile.getDestinationDirectory().set(classes.toFile());
    Path sourceDirectory = Files.createDirectories(dir.resolve("src"));
    compile.source(sourceDirectory.toFile());
    return compile;
  }

  private Provider<Directory> stateDirectory(Project project) {
    return project.getLayout().dir(project.provider(() -> state.toFile()));
  }

  @Test
  void aStartedCompileHasRunStateHashedWithTheSeveritySettingsItRunsUnder() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    compile.getOptions().setCompilerArgs(new ArrayList<>(List.of("-parameters")));

    for (boolean warningsAsErrors : List.of(true, false)) {
      new CompileFindings.Start(
              dir.toFile(),
              dir.toFile(),
              stateDirectory(project),
              project.provider(() -> warningsAsErrors),
              project.provider(() -> "settings " + warningsAsErrors),
              project.provider(() -> GeneratedPaths.DEFAULT))
          .execute(compile);

      assertThat(Files.readString(run.resolve(CompileFindings.ARGUMENTS)))
          .isEqualTo(
              CompileFindings.arguments(
                  List.of("-parameters", "warningsAsErrors=" + warningsAsErrors), dir, dir));
      assertThat(Files.readString(run.resolve(CompileFindings.SETTINGS)))
          .isEqualTo("settings " + warningsAsErrors);
      assertThat(run.resolve(CompileFindings.DIAGNOSTICS)).isEmptyFile();
      assertThat(run.resolve(CompileFindings.OWN_WERROR)).doesNotExist();
    }
  }

  @Test
  void aStartedCompileTakesTheProjectsWerrorOutAndTreatsWarningsAsErrors() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    compile.getOptions().setCompilerArgs(new ArrayList<>(List.of("-parameters", "-Werror")));

    new CompileFindings.Start(
            dir.toFile(),
            dir.toFile(),
            stateDirectory(project),
            project.provider(() -> false),
            project.provider(() -> "settings"),
            project.provider(() -> GeneratedPaths.DEFAULT))
        .execute(compile);

    assertThat(compile.getOptions().getCompilerArgs()).containsExactly("-parameters");
    assertThat(run.resolve(CompileFindings.OWN_WERROR)).isRegularFile();
    assertThat(Files.readString(run.resolve(CompileFindings.ARGUMENTS)))
        .isEqualTo(
            CompileFindings.arguments(List.of("-parameters", "warningsAsErrors=true"), dir, dir));
    assertThat(CompileFindings.passesWerror(compile, state.toFile())).isTrue();
  }

  @Test
  void aStartedCompileWithAnOutputDirectoryForProcessorsStillStarts() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    compile
        .getOptions()
        .getGeneratedSourceOutputDirectory()
        .set(Files.createDirectories(dir.resolve("generated")).toFile());

    new CompileFindings.Start(
            dir.toFile(),
            dir.toFile(),
            stateDirectory(project),
            project.provider(() -> false),
            project.provider(() -> "settings"),
            project.provider(() -> GeneratedPaths.DEFAULT))
        .execute(compile);

    assertThat(run.resolve(CompileFindings.DIAGNOSTICS)).isRegularFile();
  }

  @Test
  void aPatchingCompileRecordsNothingAndGivesTheWerrorBackWhenItFinishes() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    compile.getOptions().setCompilerArgs(new ArrayList<>(List.of("-Werror")));
    compile.getOptions().getCompilerArgumentProviders().add(new NoWarn());
    var start =
        new CompileFindings.Start(
            dir.toFile(),
            dir.toFile(),
            stateDirectory(project),
            project.provider(() -> true),
            project.provider(() -> "settings"),
            project.provider(() -> GeneratedPaths.DEFAULT));
    var finish =
        new CompileFindings.Finish(
            dir.toFile(),
            dir.toFile(),
            stateDirectory(project),
            project.provider(() -> true),
            project
                .getLayout()
                .file(project.provider(() -> dir.resolve("findings.json").toFile())));

    start.execute(compile);

    assertThat(run).doesNotExist();
    assertThat(compile.getOptions().getCompilerArgs()).isEmpty();

    finish.execute(compile);

    assertThat(compile.getOptions().getCompilerArgs()).containsExactly("-Werror");
    assertThat(state.resolve(CompileFindings.FINDINGS)).doesNotExist();
  }

  @Test
  void aFinishedCompileMergesItsSourcesAndKeepsAnyClasslessOnes() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    Files.createDirectories(dir.resolve("src/p/empty"));
    Files.writeString(dir.resolve("src/p/C.java"), "// no classes");
    start(project, compile, false);

    finish(project, false).execute(compile);

    assertThat(Files.readString(state.resolve(CompileFindings.CLASSLESS)))
        .isEqualTo("src/p/C.java\t" + ClassFiles.hash(dir.resolve("src/p/C.java")) + "\n");
    assertThat(run).isEmptyDirectory();
  }

  @Test
  void aFinishedCompileFailsOnTheWarningsItReportedWhenWarningsAreErrors() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    Files.writeString(dir.resolve("src/A.java"), "class A {}");
    start(project, compile, true);
    // javac prints some diagnostics twice: they count once.
    FileFinding warning = finding("src/A.java", 1);
    FileFinding.write(run.resolve(CompileFindings.DIAGNOSTICS), List.of(warning, warning));

    assertThatThrownBy(() -> finish(project, true).execute(compile))
        .isInstanceOf(GradleException.class)
        .hasMessage(CompileFindings.warningsFailMessage(1, true, "findings.json"));
    assertThat(FileFinding.read(state.resolve(CompileFindings.FINDINGS))).hasSize(2);
  }

  @Test
  void aFinishedCompileWithoutWarningsAsErrorsLetsItsWarningsThrough() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    Files.writeString(dir.resolve("src/A.java"), "class A {}");
    start(project, compile, false);
    FileFinding.write(run.resolve(CompileFindings.DIAGNOSTICS), List.of(finding("src/A.java", 1)));

    finish(project, false).execute(compile);

    assertThat(FileFinding.read(state.resolve(CompileFindings.FINDINGS))).hasSize(1);
  }

  @Test
  void aFinishedCompileWithWarningsAsErrorsAndNoWarningsPasses() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    start(project, compile, true);

    finish(project, true).execute(compile);

    assertThat(FileFinding.read(state.resolve(CompileFindings.FINDINGS))).isEmpty();
  }

  @Test
  void aFinishedCompileFailsOnTheProjectsWerrorAndPutsItBack() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);
    Files.writeString(dir.resolve("src/A.java"), "class A {}");
    compile.getOptions().setCompilerArgs(new ArrayList<>(List.of("-Werror")));
    start(project, compile, false);
    FileFinding.write(run.resolve(CompileFindings.DIAGNOSTICS), List.of(finding("src/A.java", 1)));

    assertThatThrownBy(() -> finish(project, false).execute(compile))
        .isInstanceOf(GradleException.class)
        .hasMessage(CompileFindings.warningsFailMessage(1, false, "findings.json"));
    assertThat(compile.getOptions().getCompilerArgs()).containsExactly("-Werror");
  }

  @Test
  void aProjectsWerrorIsKnownFromItsArgumentsAndFromAFailedCompilesMarker() throws IOException {
    Project project = project();
    JavaCompile compile = compileTask(project);

    assertThat(CompileFindings.passesWerror(compile, state.toFile())).isFalse();

    compile.getOptions().setCompilerArgs(new ArrayList<>(List.of("-Werror")));
    assertThat(CompileFindings.passesWerror(compile, state.toFile())).isTrue();

    compile.getOptions().setCompilerArgs(new ArrayList<>());
    Files.createDirectories(run);
    Files.writeString(run.resolve(CompileFindings.OWN_WERROR), "");
    assertThat(CompileFindings.passesWerror(compile, state.toFile())).isTrue();
  }

  private void start(Project project, JavaCompile compile, boolean warningsAsErrors) {
    new CompileFindings.Start(
            dir.toFile(),
            dir.toFile(),
            stateDirectory(project),
            project.provider(() -> warningsAsErrors),
            project.provider(() -> "settings"),
            project.provider(() -> GeneratedPaths.DEFAULT))
        .execute(compile);
  }

  private CompileFindings.Finish finish(Project project, boolean warningsAsErrors) {
    Provider<RegularFile> findings =
        project.getLayout().file(project.provider(() -> new File(dir.toFile(), "findings.json")));
    return new CompileFindings.Finish(
        dir.toFile(),
        dir.toFile(),
        stateDirectory(project),
        project.provider(() -> warningsAsErrors),
        findings);
  }

  // --- Sources that move between source directories ---

  @Test
  void aMovedSourcesFindingsFollowItWithoutACompile() throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    compile(
        "args",
        List.of("p/A", "p/B"),
        List.of(),
        List.of(finding("src/p/A.java", 1), finding("src/p/B.java", 2)));
    move("p/A.java");

    List<File> directories = List.of(dir.resolve("src").toFile(), dir.resolve("more").toFile());
    assertThat(CompileFindings.moved(state, dir, directories))
        .containsExactly(Map.entry("src/p/A.java", "more/p/A.java"));
    assertThat(CompileFindings.current(state, dir, directories))
        .containsExactlyInAnyOrder(finding("more/p/A.java", 1), finding("src/p/B.java", 2));
  }

  @Test
  void theNextCompileKeepsAMovedSourcesFindingsUntilItRecompilesIt() throws IOException {
    source("p/A.java", "class A {}");
    source("p/B.java", "class B {}");
    source("p/C.java", "// no classes");
    compile(
        "args",
        List.of("p/A", "p/B"),
        List.of(),
        List.of(finding("src/p/A.java", 1), finding("src/p/C.java", 3)));
    move("p/A.java");
    move("p/C.java");

    // Gradle recompiles only B, the source that changed.
    assertThat(compile("args", List.of("p/B"), List.of(), List.of()))
        .containsExactlyInAnyOrder(finding("more/p/A.java", 1), finding("more/p/C.java", 3));
    assertThat(compile("args", List.of("p/A"), List.of(), List.of()))
        .containsExactly(finding("more/p/C.java", 3));
  }

  @Test
  void aSourceThatCouldBeOneOfSeveralKeepsItsPath() throws IOException {
    source("p/package-info.java", "package p;");
    compile("args", List.of(), List.of(), List.of(finding("src/p/package-info.java", 1)));
    move("p/package-info.java");
    source("p/package-info.java", "package p;");

    List<File> directories = List.of(dir.resolve("src").toFile(), dir.resolve("more").toFile());
    assertThat(CompileFindings.moved(state, dir, directories)).isEmpty();
  }

  // --- Helpers ---

  private void move(String packagePath) throws IOException {
    Path to = dir.resolve("more").resolve(packagePath);
    Files.createDirectories(to.getParent());
    Files.move(dir.resolve("src").resolve(packagePath), to);
    sources.remove("src/" + packagePath);
    sources.put("more/" + packagePath, packagePath);
  }

  private static FileFinding finding(String file, int line) {
    return new FileFinding(
        "javac", "removal", "warning", file, line, "message " + line, ":compile");
  }

  // A source the compile lists, as the project's file and its path in its source directory.
  private void source(String packagePath, String content) throws IOException {
    Path file = dir.resolve("src").resolve(packagePath);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
    sources.put("src/" + packagePath, packagePath);
  }

  // Writes the class file javac would, for the class p/Name from Name.java, with a new stamp.
  private void write(String className) throws IOException {
    Path file = classes.resolve(className + ".class");
    Files.createDirectories(file.getParent());
    String simple = className.substring(className.lastIndexOf('/') + 1);
    Files.write(file, TestClassFiles.classFile(className, simple + ".java"));
    Files.setLastModifiedTime(file, FileTime.from(Instant.ofEpochSecond(++clock)));
  }

  // One compile: it writes and deletes class files, reports, and merges into the state.
  private List<FileFinding> compile(
      String arguments, List<String> written, List<String> deleted, List<FileFinding> reported)
      throws IOException {
    CompileFindings.begin(run, classes, arguments, "settings", false);
    for (String className : written) {
      write(className);
    }
    for (String className : deleted) {
      Files.delete(classes.resolve(className + ".class"));
    }
    FileFinding.write(run.resolve(CompileFindings.DIAGNOSTICS), reported);
    return CompileFindings.merge(state, dir, classes, sources, arguments);
  }
}
