package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Turns the source paths of findings and reports into paths in the git repository, as {@link
 * ChangedLines} names files.
 *
 * <p>Symbolic links are resolved on both sides, so a work tree reached through one, as under
 * macOS's {@code /var}, still contains its files.
 */
final class RepositoryPaths {
  private RepositoryPaths() {}

  /**
   * A lookup for package-relative paths, as SpotBugs and JaCoCo name source files.
   *
   * @param workTree the work tree's root directory
   * @param directories the source directories to search, in order
   * @return the function; null for a path found in no directory, or outside the work tree
   */
  static Function<String, @Nullable String> ofSources(File workTree, List<File> directories) {
    Path tree = real(workTree.toPath());
    List<File> searched = List.copyOf(directories);
    return sourcePath -> {
      for (File directory : searched) {
        File source = new File(directory, sourcePath);
        if (source.isFile()) {
          return relative(tree, source.toPath());
        }
      }
      return null;
    };
  }

  /**
   * A lookup for paths relative to the module, or absolute outside it, as the findings file has
   * them.
   *
   * @param workTree the work tree's root directory
   * @param projectDir the module's directory
   * @return the function; null for a path outside the work tree
   */
  static Function<String, @Nullable String> ofProject(File workTree, File projectDir) {
    Path tree = real(workTree.toPath());
    return shown -> relative(tree, SourcePaths.file(projectDir, shown).toPath());
  }

  private static @Nullable String relative(Path tree, Path source) {
    Path file = real(source);
    return file.startsWith(tree)
        ? tree.relativize(file).toString().replace(File.separatorChar, '/')
        : null;
  }

  /**
   * A path with its symbolic links resolved.
   *
   * @param path the path
   * @return the real path, or the absolute one when it can't be resolved
   */
  static Path real(Path path) {
    try {
      return path.toRealPath();
    } catch (IOException e) {
      return path.toAbsolutePath().normalize();
    }
  }
}
