package dev.balakmran.sterling;

import com.diffplug.gradle.spotless.SpotlessApply;
import dev.balakmran.sterling.internal.LintNewCodeTask;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Makes {@code stlLint} fail only on new code while {@code errorProne.newCodeFrom} is set.
 *
 * <p>The compilations {@code stlLint} runs then report every error as a warning and never fail on a
 * finding, and {@code stlLintNewCode} decides ({@link LintNewCodeTask}). Any other compilation, of
 * a Spring Boot AOT source set or a {@code JavaCompile} task of the project's own, fails as it does
 * without the setting: no later task looks at what it found.
 */
final class NewCode {
  /** The internal task that fails on compile findings on new code. */
  static final String LINT = "stlLintNewCode";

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
    Provider<Boolean> active = compilations(project, sterling).map(names -> !names.isEmpty());
    var findings = Flags.whenOn(providers, active, project.getTasks().named(Findings.TASK));
    // Only the tasks that rewrite sources: stlFmtCheck needn't wait for the other tools.
    project
        .getTasks()
        .withType(SpotlessApply.class)
        .configureEach(apply -> apply.mustRunAfter(LINT, Coverage.NEW_CODE, findings));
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
}
