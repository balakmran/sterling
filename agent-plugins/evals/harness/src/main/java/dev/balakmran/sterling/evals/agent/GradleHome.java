package dev.balakmran.sterling.evals.agent;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * Where Gradle keeps its caches and daemon registry, which a sandboxed agent has to be allowed to
 * write to if the builds it runs are to work.
 */
final class GradleHome {
  private GradleHome() {}

  /**
   * Finds Gradle's user home the way Gradle does.
   *
   * @return {@code GRADLE_USER_HOME} when it is set, else {@code .gradle} in the user's home
   */
  static Path find() {
    return find(System.getenv("GRADLE_USER_HOME"), System.getProperty("user.home", "."));
  }

  /**
   * Finds Gradle's user home from given values.
   *
   * @param variable the value of {@code GRADLE_USER_HOME}, or null when unset
   * @param home the user's home directory
   * @return the variable's directory when it isn't blank, else {@code .gradle} in {@code home}
   */
  static Path find(@Nullable String variable, String home) {
    return variable != null && !variable.isBlank() ? Path.of(variable) : Path.of(home, ".gradle");
  }
}
