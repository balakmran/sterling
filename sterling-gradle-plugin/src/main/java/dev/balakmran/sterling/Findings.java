package dev.balakmran.sterling;

import dev.balakmran.sterling.internal.CompileFindings;
import dev.balakmran.sterling.internal.DiagnosticCaps;
import dev.balakmran.sterling.internal.FindingsTask;
import dev.balakmran.sterling.internal.SterlingInfoTask;
import java.io.File;
import java.util.List;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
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
 */
final class Findings {
  /** The internal task that writes the findings file. */
  static final String TASK = "stlFindings";

  /** The findings file, relative to the build directory. */
  static final String FILE = "sterling/findings.json";

  private Findings() {}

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
    Provider<Directory> compileFindings = layout.getBuildDirectory().dir("sterling/compile");
    var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    var findings =
        tasks.register(
            TASK,
            FindingsTask.class,
            task -> {
              task.setDescription("Writes what the gate found to build/" + FILE + ".");
              task.getProjectPath().set(project.getPath());
              task.getSterlingVersion().set(ToolVersions.get("sterling"));
              // A plain file collection: the compile tasks write there, and stlFindings must not
              // run them. It runs after them instead.
              task.getCompileFindings().from(project.files(compileFindings));
              task.getOutput().set(layout.getBuildDirectory().file(FILE));
              task.getErrorProneEnabled().set(sterling.getErrorProne().getEnabled());
              task.getNullAwayActive().set(NullAway.active(sterling));
              task.mustRunAfter(
                  project
                      .getProviders()
                      .provider(() ->
                          sourceSets.stream().map(SourceSet::getCompileJavaTaskName).toList()));
            });

    tasks
        .withType(JavaCompile.class)
        .configureEach(compile ->
            compile.getOptions().getCompilerArgumentProviders().add(new DiagnosticCaps()));

    var warningsAsErrors = sterling.getErrorProne().getWarningsAsErrors();
    sourceSets.configureEach(sourceSet -> {
      String name = sourceSet.getCompileJavaTaskName();
      Provider<Directory> state = compileFindings.map(directory -> directory.dir(name));
      tasks
          .named(name, JavaCompile.class)
          .configure(compile -> {
            compile.getOutputs().dir(state).withPropertyName("sterlingFindings");
            compile.doFirst(new CompileFindings.Start(projectDir, state, warningsAsErrors));
            compile.doLast(new CompileFindings.Finish(projectDir, state));
            compile.finalizedBy(findings);
          });
    });

    // A tool that's off leaves its tool task out of the graph, so the aggregates rewrite the file.
    for (String aggregate :
        List.of(
            SterlingPlugin.LINT, SterlingPlugin.SEC, SterlingPlugin.COV, SterlingPlugin.CHECK)) {
      tasks.named(aggregate).configure(task -> task.finalizedBy(findings));
    }

    File rootDir = project.getIsolated().getRootProject().getProjectDirectory().getAsFile();
    Provider<String> findingsFile =
        project
            .getProviders()
            .provider(() ->
                SterlingPlugin.relativePath(
                    projectDir, layout.getBuildDirectory().file(FILE).get().getAsFile()));
    tasks
        .named(SterlingPlugin.INFO, SterlingInfoTask.class)
        .configure(task -> {
          String directory = SterlingPlugin.relativePath(rootDir, projectDir);
          task.getProjectDirectory().set(directory.isEmpty() ? "." : directory);
          task.getFindingsFile().set(findingsFile);
        });
  }
}
