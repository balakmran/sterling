package dev.balakmran.sterling;

import com.diffplug.gradle.spotless.SpotlessApply;
import com.github.spotbugs.snom.SpotBugsTask;
import dev.balakmran.sterling.internal.LintNewCodeTask;
import dev.balakmran.sterling.internal.SpotbugsNewCodeTask;
import dev.balakmran.sterling.internal.SpotbugsReport;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Makes {@code stlLint} and {@code stlBugs} fail only on new code while {@code
 * errorProne.newCodeFrom} and {@code spotbugs.newCodeFrom} are set.
 *
 * <p>The tools then report without failing on a finding, and a task of Sterling's own that runs
 * after them decides. It reads git, which can't be an input of the tools' cached tasks.
 *
 * <p>The compilations {@code stlLint} runs then report every error as a warning and never fail on a
 * finding, and {@code stlLintNewCode} decides ({@link LintNewCodeTask}). Any other compilation, of
 * a Spring Boot AOT source set or a {@code JavaCompile} task of the project's own, fails as it does
 * without the setting: no later task looks at what it found.
 */
final class NewCode {
  /** The Gradle property that sets {@code newCodeFrom} for Error Prone, SpotBugs and coverage. */
  static final String PROPERTY = "sterling.newCodeFrom";

  /** The internal task that fails on compile findings on new code. */
  static final String LINT = "stlLintNewCode";

  /** The internal task that fails on SpotBugs findings on new code. */
  static final String BUGS = "stlBugsNewCode";

  private NewCode() {}

  /**
   * The reference compile findings are gated from, checked when read.
   *
   * @param sterling the project's {@code sterling} extension
   * @return the reference, if one is set
   */
  static Provider<String> lintFrom(SterlingExtension sterling) {
    return Validation.notEmpty(sterling.getErrorProne().getNewCodeFrom(), "errorProne.newCodeFrom");
  }

  /**
   * The compilations {@code stlLintNewCode} judges, rather than failing themselves.
   *
   * @param project a project with the {@code java} plugin applied
   * @param sterling the project's {@code sterling} extension
   * @return the compile tasks' names; none without the setting, or while Error Prone is off
   */
  static Provider<Set<String>> compilations(Project project, SterlingExtension sterling) {
    Provider<Boolean> enabled = sterling.getErrorProne().getEnabled();
    Provider<String> from = lintFrom(sterling);
    var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    var tasks = project.getTasks();
    var plugins = project.getPluginManager();
    // Read late, so source sets and plugins that come after Sterling still count.
    return project
        .getProviders()
        .provider(() ->
            enabled.get() && from.isPresent()
                ? SpringAot.compilations(sourceSets, tasks, SpringAot.applied(plugins)).stream()
                    .map(TaskProvider::getName)
                    .collect(Collectors.toUnmodifiableSet())
                : Set.of());
  }

  /**
   * The severity flags of each compilation {@code stlLintNewCode} judges.
   *
   * @param project a project with the {@code java} plugin applied
   * @param compilations the compilations it judges
   * @return Error Prone's severity flags, by compile task name
   */
  static Provider<Map<String, List<String>>> severityFlags(
      Project project, Provider<Set<String>> compilations) {
    var tasks = project.getTasks();
    // Read late, so what the build script sets on options.errorprone counts.
    return project
        .getProviders()
        .provider(() ->
            compilations.get().stream()
                .collect(
                    Collectors.toUnmodifiableMap(
                        name -> name,
                        name ->
                            ErrorProne.severityFlags(tasks.named(name, JavaCompile.class).get()))));
  }

  /**
   * Makes Spotless format after what reads the changed lines, which formatting would move.
   *
   * @param project a project with {@code stlFindings} registered
   * @param sterling the project's {@code sterling} extension
   */
  static void formatLast(Project project, SterlingExtension sterling) {
    var providers = project.getProviders();
    Provider<Boolean> active =
        compilations(project, sterling)
            .zip(bugsActive(sterling), (names, bugs) -> bugs || !names.isEmpty());
    var findings = Flags.whenOn(providers, active, project.getTasks().named(Findings.TASK));
    // Only the tasks that rewrite sources: stlFmtCheck needn't wait for the other tools.
    project
        .getTasks()
        .withType(SpotlessApply.class)
        .configureEach(apply -> apply.mustRunAfter(LINT, BUGS, Coverage.NEW_CODE, findings));
  }

  /**
   * Registers {@code stlLintNewCode} and makes {@code stlLint} depend on it while it has work.
   *
   * @param project a project with the {@code java} plugin applied
   * @param sterling the project's {@code sterling} extension
   */
  static void configureLint(Project project, SterlingExtension sterling) {
    var tasks = project.getTasks();
    var layout = project.getLayout();
    var settings = sterling.getErrorProne();
    Provider<Set<String>> compilations = compilations(project, sterling);
    Provider<Directory> state = layout.getBuildDirectory().dir(Findings.COMPILE_STATE);
    var lint =
        tasks.register(
            LINT,
            LintNewCodeTask.class,
            task -> {
              // Internal: no group, so tasks lists only the stl* tasks people run.
              task.setDescription(
                  "Fails on compile findings on the lines changed since errorProne.newCodeFrom.");
              task.dependsOn(compilations);
              task.getNewCodeFrom().set(lintFrom(sterling));
              task.getCompilations().set(compilations);
              // A plain path: the compile tasks write there, and the dependency is above.
              task.getCompileFindings().set(state);
              task.getCompileSources().set(Findings.compileSources(project));
              task.getErrorsAsWarnings().set(settings.getErrorsAsWarnings());
              task.getWarningsAsErrors().set(settings.getWarningsAsErrors());
              task.getSeverityFlags().set(severityFlags(project, compilations));
              task.getProjectDirectory().set(layout.getProjectDirectory());
              task.getRootDirectory()
                  .set(project.getIsolated().getRootProject().getProjectDirectory());
              task.getFindingsFile().set(layout.getBuildDirectory().file(Findings.FILE));
            });
    Provider<Boolean> active = compilations.map(names -> !names.isEmpty());
    tasks
        .named(SterlingPlugin.LINT)
        .configure(task -> task.dependsOn(Flags.whenOn(project.getProviders(), active, lint)));
  }

  /**
   * The reference SpotBugs findings are gated from, checked when read.
   *
   * @param sterling the project's {@code sterling} extension
   * @return the reference, if one is set and SpotBugs is on
   */
  static Provider<String> bugsFrom(SterlingExtension sterling) {
    return Validation.notEmpty(sterling.getSpotbugs().getNewCodeFrom(), "spotbugs.newCodeFrom")
        .zip(sterling.getSpotbugs().getEnabled(), (ref, on) -> on ? ref : null);
  }

  /**
   * Whether {@code stlBugsNewCode} judges SpotBugs' findings, rather than {@code spotbugsMain}.
   *
   * @param sterling the project's {@code sterling} extension
   * @return true while a reference is set and SpotBugs is on
   */
  static Provider<Boolean> bugsActive(SterlingExtension sterling) {
    return bugsFrom(sterling).map(ref -> true).orElse(false);
  }

  /**
   * Registers {@code stlBugsNewCode} and, while it has work, makes {@code stlBugs} depend on it and
   * {@code spotbugsMain} not fail on findings.
   *
   * @param project a project with the {@code java} plugin applied
   * @param sterling the project's {@code sterling} extension
   * @param main the source set SpotBugs analyses
   * @param spotbugsMain the task that analyses it
   */
  static void configureBugs(
      Project project,
      SterlingExtension sterling,
      SourceSet main,
      TaskProvider<SpotBugsTask> spotbugsMain) {
    var layout = project.getLayout();
    Provider<Boolean> active = bugsActive(sterling);
    Property<Boolean> ignoreFailures =
        project.getObjects().property(Boolean.class).convention(false);
    // Read at configuration time only: plain values, so the tasks don't hold on to each other.
    Provider<RegularFile> report = project.provider(() -> Spotbugs.report(spotbugsMain, "xml"));
    Provider<List<File>> required = project.provider(() -> Spotbugs.requiredReports(spotbugsMain));
    var bugs =
        project
            .getTasks()
            .register(
                BUGS,
                SpotbugsNewCodeTask.class,
                task -> {
                  // Internal: no group, so tasks lists only the stl* tasks people run.
                  task.setDescription(
                      "Fails on SpotBugs findings on the code changed since spotbugs.newCodeFrom.");
                  task.dependsOn(Flags.whenOn(project.getProviders(), active, spotbugsMain));
                  task.getNewCodeFrom().set(bugsFrom(sterling));
                  task.getIgnoreFailures().set(ignoreFailures);
                  task.getXmlReport().set(report);
                  task.getClassDirectories().from(main.getOutput().getClassesDirs());
                  // SpotBugs analyses every JVM language's classes.
                  task.getSourceDirectories().from(main.getAllSource().getSourceDirectories());
                  task.getProjectDirectory().set(layout.getProjectDirectory());
                  task.getRootDirectory()
                      .set(project.getIsolated().getRootProject().getProjectDirectory());
                  task.getFindingsFile().set(layout.getBuildDirectory().file(Findings.FILE));
                });
    project
        .getTasks()
        .named(SterlingPlugin.BUGS)
        .configure(task -> task.dependsOn(Flags.whenOn(project.getProviders(), active, bugs)));

    Provider<File> reportFile = report.map(RegularFile::getAsFile);
    Property<Boolean> checked = project.getObjects().property(Boolean.class).convention(false);
    spotbugsMain.configure(task -> {
      task.doFirst(SpotbugsReport.delete(checked, required));
      task.doLast(
          SpotbugsReport.verify(checked, reportFile, required, main.getOutput().getClassesDirs()));
    });
    // ignoreFailures is a plain value, which the build script may set after Sterling is applied.
    String path = project.absoluteProjectPath(Spotbugs.TASK);
    project
        .getGradle()
        .getTaskGraph()
        .whenReady(graph -> {
          if (graph.hasTask(path) && active.get()) {
            SpotBugsTask task = spotbugsMain.get();
            ignoreFailures.set(task.getIgnoreFailures());
            checked.set(!task.getIgnoreFailures());
            task.setIgnoreFailures(true);
          }
        });
  }
}
