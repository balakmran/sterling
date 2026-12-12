package dev.balakmran.sterling;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.testing.Test;
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension;

/**
 * Has JaCoCo's agent instrument only the classes the build compiles, just before a test task runs.
 *
 * <p>Left alone, the agent rewrites every class the tests load, Spring's and Hibernate's included,
 * and the report then ignores all but the project's own. On a Spring Boot service that is most of
 * what coverage adds to the test run.
 *
 * <p>The packages come from the test task's classpath: every directory, and every jar Gradle didn't
 * download, so the classes of other modules count too ({@link TestedBy}). A jar from anywhere else,
 * such as the local Maven repository, is taken for the project's; the cost is only time. The
 * classpath is read when the task runs, because listing class files while configuring would make
 * each of them an input of the configuration cache.
 *
 * <p>{@code includes} a project sets on the task's {@code jacoco} extension are left alone. The
 * agent also instruments everything, as without Sterling, when a class has no package, which a
 * pattern can't single out, or when a jar can't be read.
 *
 * <p>It's a class rather than a lambda, so the configuration cache can store it.
 */
final class CoverageScope implements Action<Task> {
  /** The most patterns the agent is given: they go on the test JVM's command line. */
  static final int MAX_PATTERNS = 50;

  private static final String CLASS_FILE = ".class";
  private static final Pattern RELEASE = Pattern.compile("^META-INF/versions/\\d+/");
  // Where Gradle keeps downloaded artifacts, in its own cache and in a shared read-only one.
  private static final Path DOWNLOADED = Path.of("modules-2", "files-2.1");

  private final JacocoTaskExtension jacoco;
  private final FileCollection mainClasses;
  private final File caches;

  /**
   * Creates the action for one test task.
   *
   * @param jacoco the task's JaCoCo extension
   * @param mainClasses the project's main class directories, instrumented even when the task's
   *     classpath reaches them another way, such as through a jar's manifest
   * @param caches the {@code caches} directory in Gradle's user home
   */
  CoverageScope(JacocoTaskExtension jacoco, FileCollection mainClasses, File caches) {
    this.jacoco = jacoco;
    this.mainClasses = mainClasses;
    this.caches = caches;
  }

  @Override
  public void execute(Task task) {
    List<String> own = jacoco.getIncludes();
    if (!jacoco.isEnabled() || (own != null && !own.isEmpty())) {
      return;
    }
    List<File> classpath = new ArrayList<>(mainClasses.getFiles());
    classpath.addAll(((Test) task).getClasspath().getFiles());
    try {
      jacoco.setIncludes(patterns(classpath, caches.toPath()));
    } catch (IOException | UncheckedIOException e) {
      // Slower, never wrong: the agent instruments every class.
      task.getLogger().info("JaCoCo instruments every class: couldn't read the classpath", e);
    }
  }

  /**
   * The agent's {@code includes} for the classes a build compiled.
   *
   * @param classpath the class directories and jars the tests load
   * @param caches the {@code caches} directory in Gradle's user home, whose jars are left out
   * @return a pattern per package, such as {@code com.example.*}, which covers its subpackages too;
   *     empty, which the agent takes for every class, when a class has no package
   * @throws IOException if a directory or jar can't be read
   */
  static List<String> patterns(Iterable<File> classpath, Path caches) throws IOException {
    SortedSet<String> packages = new TreeSet<>();
    for (File entry : classpath) {
      if (entry.isDirectory()) {
        addDirectory(entry.toPath().toRealPath(), packages);
      } else if (entry.isFile() && !isDownloaded(entry.toPath(), caches)) {
        addJar(entry, packages);
      }
    }
    SortedSet<String> roots = roots(packages);
    while (roots.size() > MAX_PATTERNS) {
      roots = roots(parents(roots));
    }
    return roots.contains("") ? List.of() : roots.stream().map(name -> name + ".*").toList();
  }

  private static boolean isDownloaded(Path jar, Path caches) {
    return jar.startsWith(caches)
        || Stream.iterate(jar, path -> path != null, Path::getParent)
            .anyMatch(path -> path.endsWith(DOWNLOADED));
  }

  private static void addDirectory(Path directory, SortedSet<String> packages) throws IOException {
    try (Stream<Path> files = Files.walk(directory)) {
      files
          .map(file -> directory.relativize(file).toString().replace(File.separatorChar, '/'))
          .forEach(name -> addPackage(name, packages));
    }
  }

  private static void addJar(File jar, SortedSet<String> packages) throws IOException {
    try (ZipFile zip = new ZipFile(jar)) {
      zip.stream()
          .map(entry -> RELEASE.matcher(entry.getName()).replaceFirst(""))
          .forEach(name -> addPackage(name, packages));
    }
  }

  private static void addPackage(String file, SortedSet<String> packages) {
    if (file.endsWith(CLASS_FILE) && !file.equals("module-info.class")) {
      packages.add(file.substring(0, Math.max(file.lastIndexOf('/'), 0)).replace('/', '.'));
    }
  }

  // Without the packages another one's pattern already covers.
  private static SortedSet<String> roots(SortedSet<String> packages) {
    SortedSet<String> roots = new TreeSet<>();
    for (String name : packages) {
      if (roots.isEmpty() || !name.startsWith(roots.last() + ".")) {
        roots.add(name);
      }
    }
    return roots;
  }

  // One segment shorter, for the longest names only, so a lone short package keeps its pattern.
  private static SortedSet<String> parents(SortedSet<String> packages) {
    long longest = packages.stream().mapToLong(CoverageScope::segments).max().orElse(0);
    SortedSet<String> parents = new TreeSet<>();
    for (String name : packages) {
      parents.add(
          segments(name) < longest ? name : name.substring(0, Math.max(name.lastIndexOf('.'), 0)));
    }
    return parents;
  }

  private static long segments(String name) {
    return name.chars().filter(c -> c == '.').count();
  }
}
