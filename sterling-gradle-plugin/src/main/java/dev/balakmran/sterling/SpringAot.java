package dev.balakmran.sterling;

import java.util.List;
import java.util.Set;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.plugins.PluginManager;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Keeps Spring Boot's AOT source sets out of the compilations {@code stlLint} and {@code stlFix}
 * run.
 *
 * <p>With the {@code org.springframework.boot.aot} plugin applied, the {@code aot} and {@code
 * aotTest} source sets compile code that {@code processAot} and {@code processTestAot} generate
 * under {@code build/generated}, which Error Prone skips. Compiling them gains nothing and pulls
 * both slow processing tasks into the lint and fix builds. They still compile when a build asks for
 * them, as {@code compileAotJava} or {@code nativeCompile} do.
 */
final class SpringAot {
  /**
   * The Spring Boot plugin that adds the AOT source sets, applied by Spring Boot's native plugin.
   */
  static final String PLUGIN = "org.springframework.boot.aot";

  /** The source sets the AOT plugin adds. */
  private static final Set<String> SOURCE_SETS = Set.of("aot", "aotTest");

  private SpringAot() {}

  /**
   * Whether the AOT plugin is applied.
   *
   * <p>Call it when the task graph is built, not while configuring: the plugin can be applied after
   * Sterling.
   *
   * @param plugins the project's plugin manager
   * @return true when {@code org.springframework.boot.aot} is applied
   */
  static boolean applied(PluginManager plugins) {
    return plugins.hasPlugin(PLUGIN);
  }

  /**
   * The compile tasks of the source sets {@code stlLint} and {@code stlFix} run.
   *
   * <p>The source sets are told apart by name, never by where their sources are: {@code
   * src/aot/java} is one of the AOT source set's source directories too.
   *
   * @param sourceSets the project's source sets
   * @param tasks the project's tasks
   * @param skipAot whether to leave out the AOT source sets
   * @return one compile task per source set
   */
  static List<TaskProvider<JavaCompile>> compilations(
      SourceSetContainer sourceSets, TaskContainer tasks, boolean skipAot) {
    return sourceSets.stream()
        .filter(set -> !(skipAot && SOURCE_SETS.contains(set.getName())))
        .map(set -> tasks.named(set.getCompileJavaTaskName(), JavaCompile.class))
        .toList();
  }

  /**
   * The Java sources of every source set but the AOT ones.
   *
   * <p>Spotless formats these when the AOT plugin is applied. Its default is every source set's
   * sources, whose {@code build/generated/aotSources} directory is {@code processAot}'s output, so
   * even {@code stlFmt} would run it.
   *
   * @param sourceSets the project's source sets
   * @return each source set's Java sources, as a list Gradle takes as a file collection
   */
  static List<SourceDirectorySet> allJava(SourceSetContainer sourceSets) {
    return sourceSets.stream()
        .filter(set -> !SOURCE_SETS.contains(set.getName()))
        .map(SourceSet::getAllJava)
        .toList();
  }
}
