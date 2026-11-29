package dev.balakmran.sterling;

import dev.balakmran.sterling.internal.SterlingInfoTask;
import java.util.List;
import org.gradle.api.Project;

/**
 * Warns when Sterling is applied to a module it doesn't fully support, and shows it in {@code
 * stlInfo}.
 *
 * <p>The Kotlin JVM plugin applies {@code java}, so Sterling runs, but google-java-format, Error
 * Prone and NullAway only see the Java sources. Android plugins don't apply {@code java}, so
 * Sterling registers its {@code stl*} tasks and nothing else. Neither case fails the build.
 */
final class UnsupportedModules {
  /** The Kotlin JVM plugin's ID. */
  static final String KOTLIN = "org.jetbrains.kotlin.jvm";

  /** The Android plugins that build a module, by ID. */
  static final List<String> ANDROID =
      List.of(
          "com.android.application",
          "com.android.library",
          "com.android.test",
          "com.android.dynamic-feature");

  private UnsupportedModules() {}

  /**
   * Reacts to the plugins Sterling doesn't support: one warning per project and plugin, and the
   * plugin's ID in {@code stlInfo}.
   *
   * <p>The warning is logged when the project is configured, so a configuration cache hit doesn't
   * repeat it; {@code stlInfo} always shows it.
   *
   * @param project the project Sterling is applied to
   */
  static void warn(Project project) {
    project
        .getPluginManager()
        .withPlugin(
            KOTLIN,
            plugin ->
                report(
                    project,
                    KOTLIN,
                    "Sterling checks only the Java sources of "
                        + project.getPath()
                        + ": google-java-format, Error Prone and NullAway skip its Kotlin"
                        + " sources."));
    for (String id : ANDROID) {
      project
          .getPluginManager()
          .withPlugin(
              id,
              plugin ->
                  report(
                      project,
                      id,
                      "Sterling does nothing in "
                          + project.getPath()
                          + ": Android projects aren't supported."));
    }
  }

  private static void report(Project project, String id, String message) {
    project.getLogger().warn("Warning: " + message);
    project
        .getTasks()
        .named(SterlingPlugin.INFO, SterlingInfoTask.class)
        .configure(info -> info.getUnsupportedPlugins().add(id));
  }
}
