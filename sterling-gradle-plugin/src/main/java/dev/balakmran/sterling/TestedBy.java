package dev.balakmran.sterling;

import dev.balakmran.sterling.internal.CoverageDataTask;
import dev.balakmran.sterling.internal.CoverageTestsTask;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ProjectDependency;
import org.gradle.api.artifacts.ResolvableDependencies;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ProjectComponentSelector;
import org.gradle.api.artifacts.result.DependencyResult;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.attributes.Category;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;

/**
 * Coverage from tests in other modules: the {@code sterlingTestedBy} dependencies.
 *
 * <p>Each module publishes one variant with the execution data of its counted test tasks, and
 * {@code stlCovTestedBy} copies what the named modules publish. Gradle's {@code jacoco} plugin
 * publishes a variant per test suite instead, which is ambiguous for a module with two suites.
 * Everything crosses modules through dependency resolution, as Isolated Projects requires.
 */
final class TestedBy {
  static final String TESTS = "stlCovTests";
  static final String TASK = "stlCovTestedBy";
  static final String DEPENDENCIES = "sterlingTestedBy";
  private static final String DATA = "sterlingTestedByData";
  private static final String ELEMENTS = "sterlingCoverageElements";
  // Gradle's jacoco and java variants have other categories, so none of them can match.
  private static final String CATEGORY = "sterling-coverage-data";

  private TestedBy() {}

  /**
   * Publishes this module's execution data, and registers {@code sterlingTestedBy} and the task
   * that copies its modules' data.
   *
   * @param project a project with the {@code java} plugin applied
   * @param enabled {@code coverage.enabled}; while it's off nothing is published, so data left by
   *     an earlier run doesn't count
   * @param data the counted test tasks' execution data files
   * @param counted the counted test tasks' names
   * @return the copying task
   */
  static TaskProvider<CoverageDataTask> register(
      Project project,
      Provider<Boolean> enabled,
      Provider<List<File>> data,
      Provider<List<String>> counted) {
    var tests =
        project
            .getTasks()
            .register(
                TESTS,
                CoverageTestsTask.class,
                task -> {
                  // Internal: no group, so tasks lists only the stl* tasks people run.
                  task.setDescription("Marks whether the counted tests are in the build.");
                  task.getMarker()
                      .set(
                          project
                              .getLayout()
                              .getBuildDirectory()
                              .file("sterling/" + CoverageTestsTask.MARKER));
                });
    Provider<RegularFile> marker = tests.flatMap(CoverageTestsTask::getMarker);
    publish(
        project,
        project
            .getProviders()
            .provider(() -> {
              List<File> files = new ArrayList<>();
              if (enabled.get()) {
                files.addAll(data.get());
                files.add(marker.get().getAsFile());
              }
              return files;
            }),
        tests,
        counted);
    var dependencies =
        project
            .getConfigurations()
            .dependencyScope(
                DEPENDENCIES,
                scope ->
                    scope.setDescription("Modules whose tests count towards this one's coverage."));
    var resolved =
        project
            .getConfigurations()
            .resolvable(
                DATA,
                configuration -> {
                  configuration.setDescription(
                      "The execution data of the sterlingTestedBy modules.");
                  configuration.extendsFrom(dependencies.get());
                  attributes(project, configuration);
                });
    return project
        .getTasks()
        .register(
            TASK,
            CoverageDataTask.class,
            task -> {
              // Internal: no group, so tasks lists only the stl* tasks people run.
              task.setDescription("Copies the coverage data of the sterlingTestedBy modules.");
              ResolvableDependencies incoming = resolved.get().getIncoming();
              // Lenient, so the task can say which module doesn't apply Sterling.
              task.getExecutionData()
                  .from(marker, incoming.artifactView(view -> view.lenient(true)).getFiles());
              task.getWithoutSterling()
                  .set(
                      incoming.getResolutionResult().getRootComponent().map(TestedBy::withoutData));
              task.getDestination().set(copiedData(project));
            });
  }

  /**
   * Where {@code stlCovTestedBy} copies the data. It carries no dependency on the task, so the
   * report can read it in a build that doesn't run the task.
   *
   * @param project the project
   * @return the directory
   */
  static Provider<Directory> copiedData(Project project) {
    return project.getLayout().getBuildDirectory().dir("sterling/tested-by");
  }

  /**
   * The modules named in {@code sterlingTestedBy}, for {@code stlInfo}. Nothing is resolved.
   *
   * @param project a project with {@code sterlingTestedBy}
   * @return the project paths, sorted; a dependency that isn't a project is given as its name
   */
  static List<String> modules(Project project) {
    return project.getConfigurations().getByName(DEPENDENCIES).getAllDependencies().stream()
        .map(TestedBy::name)
        .sorted()
        .toList();
  }

  private static void publish(Project project, Provider<List<File>> files, Object... builtBy) {
    project
        .getConfigurations()
        .consumable(
            ELEMENTS,
            elements -> {
              elements.setDescription("JaCoCo execution data, for the modules these tests cover.");
              attributes(project, elements);
              elements.getOutgoing().artifacts(files, artifact -> artifact.builtBy(builtBy));
            });
  }

  private static String name(Dependency dependency) {
    return dependency instanceof ProjectDependency module ? module.getPath() : dependency.getName();
  }

  private static void attributes(Project project, Configuration configuration) {
    configuration
        .getAttributes()
        .attribute(
            Category.CATEGORY_ATTRIBUTE, project.getObjects().named(Category.class, CATEGORY));
  }

  // A module without Sterling has no matching variant, or only the legacy default one.
  private static List<String> withoutData(ResolvedComponentResult root) {
    return root.getDependencies().stream()
        .filter(dependency -> !hasData(dependency))
        .map(dependency -> name(dependency.getRequested()))
        .sorted()
        .toList();
  }

  // The path rather than the display name, which Gradle versions quote differently.
  private static String name(ComponentSelector requested) {
    return requested instanceof ProjectComponentSelector module
        ? module.getProjectPath()
        : requested.getDisplayName();
  }

  private static boolean hasData(DependencyResult dependency) {
    if (!(dependency instanceof ResolvedDependencyResult resolved)) {
      return false;
    }
    var attributes = resolved.getResolvedVariant().getAttributes();
    return attributes.keySet().stream()
        .filter(key -> key.getName().equals(Category.CATEGORY_ATTRIBUTE.getName()))
        .anyMatch(key -> CATEGORY.equals(String.valueOf(attributes.getAttribute(key))));
  }
}
