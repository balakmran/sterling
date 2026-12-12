package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Counts a project's packages, and those marked {@code @NullMarked} or {@code @NullUnmarked}, for
 * {@code stlInfo}.
 *
 * <p>A package is a directory under a source directory that holds a {@code .java} file, named by
 * its path from that source directory as a dotted Java name ({@code com.example.orders}; {@code ""}
 * for the default package), so one split across source directories counts once. It's {@code
 * @NullMarked} when its {@code package-info.java} has {@code @NullMarked} or {@code
 * @org.jspecify.annotations.NullMarked} on the package declaration, in any source directory, or
 * when a {@code module-info.java} has it on the module declaration, which marks every package of
 * the module. It's {@code @NullUnmarked} when its {@code package-info.java} has that annotation
 * instead, and that wins over the module, as it does for NullAway. {@code module-info.java} isn't a
 * package itself. Classes marked one by one aren't counted.
 *
 * <p>A package with neither annotation is unmarked, unless a {@code @NullMarked} module covers it,
 * in which case none is.
 *
 * @param total the packages
 * @param nullMarked those {@code @NullMarked}, directly or through the module, and not {@code
 *     @NullUnmarked}
 * @param nullUnmarked those marked {@code @NullUnmarked}
 * @param unmarked the packages with neither annotation, sorted by name; empty when the module is
 *     {@code @NullMarked}
 */
record NullMarkedPackages(int total, int nullMarked, int nullUnmarked, List<String> unmarked) {
  private static final Pattern COMMENTS = Pattern.compile("/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);
  private static final Pattern PACKAGE = Pattern.compile("\\bpackage\\s+[\\w.\\s]+;");
  private static final Pattern MODULE = Pattern.compile("\\b(?:open\\s+)?module\\s+[\\w.\\s]+\\{");
  private static final Pattern NULL_MARKED = annotation("NullMarked");
  private static final Pattern NULL_UNMARKED = annotation("NullUnmarked");

  NullMarkedPackages {
    unmarked = List.copyOf(unmarked);
  }

  private static Pattern annotation(String name) {
    return Pattern.compile(
        "@\\s*(?:org\\s*\\.\\s*jspecify\\s*\\.\\s*annotations\\s*\\.\\s*)?" + name + "\\b");
  }

  /**
   * Counts the packages under some source directories.
   *
   * @param sourceDirectories the source directories; ones that don't exist count for nothing
   * @return the counts
   */
  static NullMarkedPackages of(Collection<File> sourceDirectories) {
    Set<String> packages = new TreeSet<>();
    Set<String> marked = new TreeSet<>();
    Set<String> unmarked = new TreeSet<>();
    boolean moduleMarked = false;
    for (File directory : sourceDirectories) {
      Path root = directory.toPath();
      if (!Files.isDirectory(root)) {
        continue;
      }
      List<Path> files;
      try (Stream<Path> walk = Files.walk(root)) {
        files =
            walk.filter(file -> file.toString().endsWith(".java") && Files.isRegularFile(file))
                .toList();
      } catch (IOException e) {
        throw FileErrors.of("Couldn't list the sources in " + root, e);
      } catch (UncheckedIOException e) {
        // The walk's own, for a directory below the root.
        throw FileErrors.of(
            "Couldn't list the sources in " + root, Objects.requireNonNull(e.getCause()));
      }
      for (Path file : files) {
        Path relative = root.relativize(file);
        String fileName = relative.toFile().getName();
        Path parent = relative.getParent();
        if (parent == null && fileName.equals("module-info.java")) {
          moduleMarked |= annotatedIn(file, MODULE, NULL_MARKED);
          continue;
        }
        String name = parent == null ? "" : parent.toString().replace(File.separatorChar, '.');
        packages.add(name);
        if (fileName.equals("package-info.java")) {
          if (annotatedIn(file, PACKAGE, NULL_UNMARKED)) {
            unmarked.add(name);
          } else if (annotatedIn(file, PACKAGE, NULL_MARKED)) {
            marked.add(name);
          }
        }
      }
    }
    // A package split across source directories can carry both; @NullUnmarked wins.
    marked.removeAll(unmarked);
    int nullUnmarked = unmarked.size();
    if (moduleMarked) {
      return new NullMarkedPackages(
          packages.size(), packages.size() - nullUnmarked, nullUnmarked, List.of());
    }
    List<String> neither =
        packages.stream()
            .filter(name -> !marked.contains(name) && !unmarked.contains(name))
            .toList();
    return new NullMarkedPackages(packages.size(), marked.size(), nullUnmarked, neither);
  }

  // Whether the annotations before the package or module declaration include the annotation.
  // ISO-8859-1 decodes any bytes, and the tokens matched are ASCII: right for a UTF-8 source too.
  private static boolean annotatedIn(Path file, Pattern declarationPattern, Pattern annotation) {
    String text;
    try {
      text = Files.readString(file, StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read " + file, e);
    }
    String source = COMMENTS.matcher(text).replaceAll(" ");
    Matcher declaration = declarationPattern.matcher(source);
    return declaration.find()
        && annotation.matcher(source.substring(0, declaration.start())).find();
  }
}
