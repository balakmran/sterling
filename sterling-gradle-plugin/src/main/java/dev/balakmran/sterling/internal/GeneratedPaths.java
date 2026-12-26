package dev.balakmran.sterling.internal;

import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;

/**
 * Tells generated sources by their path: those in a directory whose name starts with {@code
 * generate}, directly under a build directory.
 *
 * <p>Any directory named {@code build} counts as one, and so does the project's own wherever {@code
 * layout.buildDirectory} puts it. Error Prone, formatting, SpotBugs, coverage and the findings file
 * all follow this one rule.
 */
public final class GeneratedPaths {
  /** Sources under any {@code build/generate*} directory, with either separator. */
  static final String DEFAULT = ".*[/\\\\]build[/\\\\]" + generate();

  private GeneratedPaths() {}

  /**
   * The rule for one project, read when it's needed: a build script can move the build directory
   * after Sterling is applied.
   *
   * @param project the project
   * @return a regular expression that matches the whole path of a generated source
   */
  public static Provider<String> pattern(Project project) {
    File root = project.getIsolated().getRootProject().getProjectDirectory().getAsFile();
    return project
        .getLayout()
        .getBuildDirectory()
        .map(directory -> pattern(root.toPath(), directory.getAsFile().toPath()));
  }

  /**
   * The rule for one build directory.
   *
   * <p>Error Prone takes it as a compiler argument, which is part of the build cache key. So a
   * build directory inside the root project is matched by its path from there, and only one outside
   * it by its absolute path. Error Prone's options can't hold white space, so neither does the
   * result.
   *
   * @param root the root project's directory
   * @param buildDirectory the project's build directory
   * @return {@link #DEFAULT}, and the build directory's own pattern when that doesn't cover it
   */
  static String pattern(Path root, Path buildDirectory) {
    Path base = root.toAbsolutePath().normalize();
    Path build = buildDirectory.toAbsolutePath().normalize();
    if (build.endsWith("build")) {
      return DEFAULT;
    }
    if (build.startsWith(base) && !build.equals(base)) {
      return DEFAULT + "|.*[/\\\\]" + quoted(base.relativize(build)) + "[/\\\\]" + generate();
    }
    // An absolute path always has a root.
    String anchor = Objects.requireNonNull(build.getRoot()).toString().replaceAll("[/\\\\]+$", "");
    return DEFAULT + "|" + quote(anchor) + "[/\\\\]+" + quoted(build) + "[/\\\\]" + generate();
  }

  /**
   * Whether a source directory holds generated code.
   *
   * @param directory a source directory
   * @param pattern the project's rule, from {@link #pattern(Project)}
   * @return true for a directory the rule matches, or one inside it
   */
  public static boolean isGenerated(File directory, String pattern) {
    return (directory.getPath() + File.separator).matches(pattern);
  }

  private static String generate() {
    return "generate[^/\\\\]*[/\\\\].*";
  }

  private static String quoted(Path path) {
    return StreamSupport.stream(path.spliterator(), false)
        .map(name -> quote(name.toString()))
        .collect(Collectors.joining("[/\\\\]"));
  }

  // Not Pattern.quote, which keeps white space as it is.
  private static String quote(String text) {
    StringBuilder quoted = new StringBuilder();
    text.codePoints()
        .forEach(c -> {
          if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
            quoted.appendCodePoint(c);
          } else {
            quoted.append(String.format("\\x{%x}", c));
          }
        });
    return quoted.toString();
  }
}
