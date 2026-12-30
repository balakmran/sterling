package dev.balakmran.sterling.evals.workspace;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;

/**
 * Builds the jars of a mock Maven repository from the Java sources committed in their place, so the
 * fixtures hold no binaries, which nobody can review.
 *
 * <p>A directory named after a jar with {@value #SUFFIX} added, such as {@code lib-1.0.0.jar.src/},
 * holds that jar's sources in their package directories. The jars are kept in memory: the fixture's
 * own directory is never written to.
 */
final class SourceJars {
  /** What a jar's source directory adds to the jar's name. */
  static final String SUFFIX = ".src";

  private static final String JAR_SOURCES = ".jar" + SUFFIX;
  // The oldest time a zip entry can hold, so a jar is the same from one run to the next.
  private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(1980, 1, 1, 0, 0);

  private SourceJars() {}

  /**
   * Compiles and packs every jar that {@code repository} has the sources of.
   *
   * @param repository the Maven repository's root; a missing one has no jars
   * @return each jar's bytes by its path under the root, with {@code /} between names
   * @throws IOException if the sources can't be read or don't compile, or this JVM has no compiler
   */
  static Map<String, byte[]> build(Path repository) throws IOException {
    Map<String, byte[]> jars = new TreeMap<>();
    if (!Files.isDirectory(repository)) {
      return jars;
    }
    for (Path sources :
        walk(repository, p -> Files.isDirectory(p) && Trees.name(p).endsWith(JAR_SOURCES))) {
      String path = slashed(repository.relativize(sources));
      jars.put(path.substring(0, path.length() - SUFFIX.length()), buildJar(sources));
    }
    return jars;
  }

  private static byte[] buildJar(Path sources) throws IOException {
    Path classes = Files.createTempDirectory("sterling-eval-classes");
    try {
      compile(sources, classes);
      return pack(classes);
    } finally {
      Trees.delete(classes);
    }
  }

  private static void compile(Path sources, Path classes) throws IOException {
    @Nullable JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler == null) {
      throw new IOException("The evals need a JDK: this Java has no compiler to build " + sources);
    }
    List<Path> files =
        walk(
            sources,
            p ->
                Files.isRegularFile(p)
                    && Trees.name(p).endsWith(".java")
                    && !Trees.isDesktopFile(Trees.name(p)));
    if (files.isEmpty()) {
      throw new IOException(sources + " has no .java files.");
    }
    StringWriter output = new StringWriter();
    // Java 17 bytecode, which every fixture's toolchain can read.
    List<String> options = List.of("--release", "17", "-proc:none", "-d", classes.toString());
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
      boolean compiled =
          compiler
              .getTask(
                  output, manager, null, options, null, manager.getJavaFileObjectsFromPaths(files))
              .call();
      if (!compiled) {
        throw new IOException(sources + " doesn't compile:\n" + output);
      }
    }
  }

  private static byte[] pack(Path classes) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream jar = new ZipOutputStream(bytes)) {
      for (Path file : walk(classes, Files::isRegularFile)) {
        ZipEntry entry = new ZipEntry(slashed(classes.relativize(file)));
        entry.setTimeLocal(ENTRY_TIME);
        jar.putNextEntry(entry);
        Files.copy(file, jar);
        jar.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  private static List<Path> walk(Path root, Predicate<Path> keep) throws IOException {
    try (Stream<Path> paths = Files.walk(root)) {
      return paths.filter(keep).sorted().toList();
    }
  }

  private static String slashed(Path relative) {
    return relative.toString().replace('\\', '/');
  }
}
