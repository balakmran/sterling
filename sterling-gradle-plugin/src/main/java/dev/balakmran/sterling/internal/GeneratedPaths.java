package dev.balakmran.sterling.internal;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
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
   * <p>Error Prone takes it as a compiler argument, which is part of the build cache key. So the
   * build directory is matched by its path from the root project, without the {@code ..} steps of
   * one outside it: that's the same in every checkout, and has no Windows drive, which Error Prone
   * writes as {@code /C:/}. Error Prone's options can't hold white space, so neither does the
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
    List<String> names = names(base, build);
    return names.isEmpty()
        ? DEFAULT
        : DEFAULT
            + "|.*[/\\\\]"
            + names.stream().map(GeneratedPaths::quote).collect(Collectors.joining("[/\\\\]"))
            + "[/\\\\]"
            + generate();
  }

  // The names that lead to the build directory: from the root project, or all of them when it's on
  // another drive or holds the root project itself.
  private static List<String> names(Path base, Path build) {
    if (Objects.equals(base.getRoot(), build.getRoot())) {
      List<String> fromBase = names(base.relativize(build));
      if (!fromBase.isEmpty()) {
        return fromBase;
      }
    }
    return names(build);
  }

  private static List<String> names(Path path) {
    return StreamSupport.stream(path.spliterator(), false)
        .map(Path::toString)
        .filter(name -> !name.isEmpty() && !name.equals(".."))
        .toList();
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
