package dev.balakmran.sterling;

import dev.balakmran.sterling.internal.GeneratedPaths;
import java.io.File;
import java.util.List;
import java.util.Set;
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
   * Whether a source set is one the AOT plugin adds.
   *
   * @param sourceSet the source set
   * @return true for {@code aot} and {@code aotTest}
   */
  static boolean isAot(SourceSet sourceSet) {
    return SOURCE_SETS.contains(sourceSet.getName());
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
   * The Java source directories of every source set, as plain files.
   *
   * <p>Spotless formats what's in them. A source set's own directory collection carries a
   * dependency on each task that generates into it, such as {@code processAot} or protobuf's {@code
   * generateProto}, so even {@code stlFmt} would run those and the compilations they need. The
   * plain files carry none, and directories under {@code build/generate*} are left out.
   *
   * @param sourceSets the project's source sets
   * @param skipAot whether to leave out the AOT source sets
   * @param generated the project's rule for generated sources, from {@link GeneratedPaths}
   * @return each source set's Java source directories, without generated ones
   */
  static List<File> javaSourceDirectories(
      SourceSetContainer sourceSets, boolean skipAot, String generated) {
    return sourceSets.stream()
        .filter(set -> !(skipAot && SOURCE_SETS.contains(set.getName())))
        .flatMap(set -> set.getAllJava().getSrcDirs().stream())
        .filter(directory -> !GeneratedPaths.isGenerated(directory, generated))
        .toList();
  }
}
