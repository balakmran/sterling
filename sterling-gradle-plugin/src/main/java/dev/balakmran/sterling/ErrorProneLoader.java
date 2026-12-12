package dev.balakmran.sterling;

import dev.balakmran.sterling.internal.ErrorProneLoaderTask;
import dev.balakmran.sterling.internal.OpenProcessing;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Keeps Error Prone loaded between compilations.
 *
 * <p>Gradle loads the annotation processor path from nothing for each compilation, even in a
 * compiler process that is already warm, so every module pays for loading Error Prone again. {@code
 * stlErrorProneLoader} writes a small jar with a javac plugin that comes before Error Prone on that
 * path and starts it from classes that stay loaded. When it can't, Error Prone runs as it would
 * without it.
 */
final class ErrorProneLoader {
  static final String TASK = "stlErrorProneLoader";

  private ErrorProneLoader() {}

  /**
   * Registers the task, and puts its jar on Error Prone's path while Error Prone is on.
   *
   * @param project a project with the {@code net.ltgt.errorprone} plugin applied
   * @param enabled whether Error Prone is on
   */
  static void configure(Project project, Provider<Boolean> enabled) {
    var loader =
        project
            .getTasks()
            .register(
                TASK,
                ErrorProneLoaderTask.class,
                task -> {
                  // Internal: no group, so tasks lists only the stl* tasks people run.
                  task.setDescription("Writes the jar that keeps Error Prone loaded.");
                  task.getJar()
                      .set(
                          project
                              .getLayout()
                              .getBuildDirectory()
                              .file("sterling/errorprone-loader.jar"));
                });
    // Created now: the action below runs at resolution time, when Project mustn't be touched.
    Dependency jar =
        project
            .getDependencies()
            .create(project.files(loader.flatMap(ErrorProneLoaderTask::getJar)));
    project
        .getConfigurations()
        .named("errorprone")
        .configure(errorprone ->
            errorprone.withDependencies(dependencies -> {
              if (enabled.get()) {
                dependencies.add(jar);
              }
            }));
    project
        .getTasks()
        .withType(JavaCompile.class)
        .configureEach(compile ->
            compile
                .getOptions()
                .getForkOptions()
                .getJvmArgumentProviders()
                .add(new OpenProcessing(enabled)));
  }
}
