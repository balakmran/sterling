package dev.balakmran.sterling;

import com.github.spotbugs.snom.SpotBugsTask;
import dev.balakmran.sterling.internal.CompileFindings;
import dev.balakmran.sterling.internal.CoverageNewCodeTask;
import dev.balakmran.sterling.internal.CoverageSummaryTask;
import dev.balakmran.sterling.internal.DiagnosticCaps;
import dev.balakmran.sterling.internal.FindingsTask;
import dev.balakmran.sterling.internal.GeneratedPaths;
import dev.balakmran.sterling.internal.SterlingInfoTask;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Writes what the gate found to {@code build/sterling/findings.json}, one file per module, for
 * coding agents and CI steps to read without parsing Gradle's console.
 *
 * <p>Each source set's compile task keeps the diagnostics javac prints as one of its outputs
 * ({@link CompileFindings}), and {@code stlFindings}, which finalizes it, writes the file. javac's
 * caps on printed warnings and errors are raised on every compilation ({@link DiagnosticCaps}).
 *
 * <p>{@code stlFindings} reads SpotBugs' XML report itself. The coverage tasks write their findings
 * to {@code build/sterling/coverage.tsv} and {@code new-code-coverage.tsv}, and it takes the one of
 * the task that verifies coverage: {@code stlCovNewCode} while {@code coverage.newCodeFrom} is set,
 * {@code stlCovSummary} otherwise. It finalizes each of those tools' tasks and runs after them.
 */
final class Findings {
  /** The internal task that writes the findings file. */
  static final String TASK = "stlFindings";

  /** The findings file, relative to the build directory. */
  static final String FILE = "sterling/findings.json";

  /** Where the compile tasks keep their findings, relative to the build directory. */
  static final String COMPILE_STATE = "sterling/compile";

  private Findings() {}

  /**
   * Whether Sterling captures a compilation's findings: true for each source set's compilation.
   *
   * @param sourceSets the project's source sets
   * @param compile the compilation
   * @return true when a source set compiles with it
   */
  static boolean captures(SourceSetContainer sourceSets, JavaCompile compile) {
    return sourceSets.stream()
        .anyMatch(sourceSet -> sourceSet.getCompileJavaTaskName().equals(compile.getName()));
  }

  /**
   * Registers {@code stlFindings} and keeps each source set's compile findings.
   *
   * @param project a project with the {@code java} plugin applied
   * @param sterling the project's {@code sterling} extension
   */
  static void configure(Project project, SterlingExtension sterling) {
    var tasks = project.getTasks();
    var layout = project.getLayout();
    File projectDir = project.getProjectDir();
    File rootDir = project.getIsolated().getRootProject().getProjectDirectory().getAsFile();
    Provider<Directory> compileFindings = layout.getBuildDirectory().dir(COMPILE_STATE);
    var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    // SpotBugs analyses every JVM language's classes.
    var mainSources = sourceSets.getByName("main").getAllSource().getSourceDirectories();
    var spotbugsMain = tasks.named(Spotbugs.TASK, SpotBugsTask.class);
    Provider<RegularFile> coveragePart = layout.getBuildDirectory().file("sterling/coverage.tsv");
    // Not coverage-new-code.tsv: Sterling before 0.14.0 reads that and can't read these rows.
    Provider<RegularFile> newCodePart =
        layout.getBuildDirectory().file("sterling/new-code-coverage.tsv");
    var coverage = sterling.getCoverage();
    var errorProne = sterling.getErrorProne();
    Provider<Set<String>> newCodeCompilations = NewCode.compilations(project, sterling);
    var findings =
        tasks.register(
            TASK,
            FindingsTask.class,
            task -> {
              task.setDescription("Writes what the gate found to build/" + FILE + ".");
              task.getProjectPath().set(project.getPath());
              task.getSterlingVersion().set(ToolVersions.get("sterling"));
              task.getProfile().set(sterling.getProfile().map(Enum::name));
              task.getErrorsAsWarnings().set(errorProne.getErrorsAsWarnings());
              task.getWarningsAsErrors().set(errorProne.getWarningsAsErrors());
              task.getSeverityFlags().set(NewCode.severityFlags(project, newCodeCompilations));
              task.getNewCodeCompilations().set(newCodeCompilations);
              task.getLintNewCodeFrom().set(NewCode.lintFrom(sterling));
              task.getBugsNewCodeFrom().set(NewCode.bugsFrom(sterling));
              task.getOutputs().upToDateWhen(FindingsTask.readsNoGit());
              // A plain file collection: the compile tasks write there, and stlFindings must not
              // run them. It runs after them instead.
              task.getCompileFindings().from(project.files(compileFindings));
              task.getCompileSources().set(compileSources(project));
              task.getOutput().set(layout.getBuildDirectory().file(FILE));
              task.getErrorProneEnabled().set(sterling.getErrorProne().getEnabled());
              task.getNullAwayActive().set(NullAway.active(sterling));
              // A plain provider, so the report doesn't make stlFindings run spotbugsMain.
              task.getSpotbugsReport()
                  .from(project.provider(() -> Spotbugs.report(spotbugsMain, "xml")));
              task.getSourceDirectories().from(mainSources);
              task.getProjectDirectory().set(layout.getProjectDirectory());
              task.getSpotbugsTask().set(taskPath(project, Spotbugs.TASK));
              task.getSpotbugsEnabled().set(sterling.getSpotbugs().getEnabled());
              task.getCoverageFindings().from(project.files(coveragePart));
              task.getNewCodeFindings().from(project.files(newCodePart));
              task.getCoverageEnabled().set(coverage.getEnabled());
              task.getNewCodeOnly().set(coverage.getNewCodeFrom().map(ref -> true).orElse(false));
              task.mustRunAfter(
                  project
                      .getProviders()
                      .provider(() ->
                          sourceSets.stream().map(SourceSet::getCompileJavaTaskName).toList()));
              task.mustRunAfter(
                  Spotbugs.TASK,
                  Spotbugs.SUMMARY_TASK,
                  Coverage.VERIFICATION,
                  Coverage.SUMMARY,
                  Coverage.NEW_CODE,
                  NewCode.LINT,
                  NewCode.BUGS);
            });

    tasks
        .named(Coverage.SUMMARY, CoverageSummaryTask.class)
        .configure(task -> {
          task.getFindingsPart().set(coveragePart);
          task.getProjectDirectory().set(layout.getProjectDirectory());
          task.getVerificationPath().set(taskPath(project, Coverage.VERIFICATION));
        });
    tasks
        .named(Coverage.NEW_CODE, CoverageNewCodeTask.class)
        .configure(task -> task.getFindingsPart().set(newCodePart));
    for (String tool :
        List.of(
            Spotbugs.TASK, Coverage.VERIFICATION, Coverage.NEW_CODE, NewCode.LINT, NewCode.BUGS)) {
      tasks.named(tool).configure(task -> task.finalizedBy(findings));
    }

    tasks
        .withType(JavaCompile.class)
        .configureEach(compile ->
            compile.getOptions().getCompilerArgumentProviders().add(new DiagnosticCaps()));

    Provider<String> generated = GeneratedPaths.pattern(project);
    var warningsAsErrors = sterling.getErrorProne().getWarningsAsErrors();
    sourceSets.configureEach(sourceSet -> {
      String name = sourceSet.getCompileJavaTaskName();
      Provider<Directory> state = compileFindings.map(directory -> directory.dir(name));
      Provider<String> severities =
          severities(errorProne, newCodeCompilations.map(names -> names.contains(name)));
      tasks
          .named(name, JavaCompile.class)
          .configure(compile -> {
            compile.getOutputs().dir(state).withPropertyName("sterlingFindings");
            compile.doFirst(
                new CompileFindings.Start(
                    projectDir, rootDir, state, warningsAsErrors, severities, generated));
            compile.doLast(
                new CompileFindings.Finish(
                    projectDir,
                    rootDir,
                    state,
                    warningsAsErrors,
                    layout.getBuildDirectory().file(FILE)));
            compile.finalizedBy(findings);
          });
    });

    // Runs whenever a compile is in the graph, even one another module's failure skips.
    tasks.named(SterlingPlugin.TOOLCHAIN_CHECK).configure(task -> task.finalizedBy(findings));

    // A tool that's off leaves its tool task out of the graph, so the aggregates rewrite the file.
    // Not stlCheck, which runs these three: it also waits for the format check, so stlFindings
    // would too, and formatting in the same build has to run after stlFindings.
    for (String aggregate : List.of(SterlingPlugin.LINT, SterlingPlugin.BUGS, SterlingPlugin.COV)) {
      tasks.named(aggregate).configure(task -> task.finalizedBy(findings));
    }

    Provider<String> findingsFile =
        project
            .getProviders()
            .provider(() ->
                SterlingPlugin.relativePath(
                    projectDir, layout.getBuildDirectory().file(FILE).get().getAsFile()));
    tasks
        .named(SterlingPlugin.INFO, SterlingInfoTask.class)
        .configure(task -> {
          task.getWerrorTasks()
              .set(
                  project
                      .getProviders()
                      .provider(() ->
                          sourceSets.stream()
                              .map(SourceSet::getCompileJavaTaskName)
                              .filter(name ->
                                  CompileFindings.passesWerror(
                                      tasks.named(name, JavaCompile.class).get(),
                                      compileFindings.get().dir(name).getAsFile()))
                              .toList()));
          String directory = SterlingPlugin.relativePath(rootDir, projectDir);
          task.getProjectDirectory().set(directory.isEmpty() ? "." : directory);
          task.getFindingsFile().set(findingsFile);
        });
  }

  /**
   * Each source set's compile task, by name, with its Java source directories.
   *
   * @param project a project with the {@code java} plugin applied
   * @return the source directories, without the AOT source sets', which the gate leaves out
   */
  static Provider<Map<String, List<File>>> compileSources(Project project) {
    var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    return project
        .getProviders()
        .provider(() -> {
          // stlLint and stlCheck leave the AOT source sets out; so does this.
          boolean skipAot = SpringAot.applied(project.getPluginManager());
          return sourceSets.stream()
              .filter(sourceSet -> !(skipAot && SpringAot.isAot(sourceSet)))
              .collect(
                  Collectors.toMap(
                      SourceSet::getCompileJavaTaskName,
                      sourceSet -> List.copyOf(sourceSet.getJava().getSrcDirs())));
        });
  }

  // The settings a compile records beside its findings, to tell later whether they still hold.
  private static Provider<String> severities(
      ErrorProneSettings errorProne, Provider<Boolean> newCodeOnly) {
    return errorProne
        .getErrorsAsWarnings()
        .zip(errorProne.getWarningsAsErrors(), List::of)
        .zip(
            newCodeOnly,
            (severities, judgedLater) ->
                CompileFindings.settings(severities.get(0), severities.get(1), judgedLater));
  }

  /**
   * The path of one of the project's tasks, such as {@code :core:spotbugsMain}.
   *
   * @param project the project
   * @param name the task's name
   * @return its path
   */
  static String taskPath(Project project, String name) {
    return (project.getPath().equals(":") ? "" : project.getPath()) + ":" + name;
  }
}
