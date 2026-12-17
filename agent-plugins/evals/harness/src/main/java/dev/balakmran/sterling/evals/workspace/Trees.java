package dev.balakmran.sterling.evals.workspace;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/** Copies and deletes directory trees, which the JDK has no one-call way to do. */
public final class Trees {
  // Lower-cased, since case-insensitive file systems spell them either way.
  private static final Set<String> DESKTOP_FILES =
      Set.of(".ds_store", "thumbs.db", "ehthumbs.db", "desktop.ini");

  private Trees() {}

  /**
   * Copies a tree, keeping each file's executable bit and skipping symbolic links.
   *
   * <p>Files a desktop leaves in folders are never copied, so they don't reach an eval's project or
   * its commits: see {@link #isDesktopFile(String)}.
   *
   * @param from the source directory
   * @param to the destination, created if needed; existing files are overwritten
   * @param skip tells whether to leave out a path, given relative to {@code from}; a skipped
   *     directory is left out with everything in it
   * @throws IOException if a file can't be copied
   */
  public static void copy(Path from, Path to, Predicate<Path> skip) throws IOException {
    Files.walkFileTree(
        from,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
              throws IOException {
            Path relative = from.relativize(dir);
            if (!relative.toString().isEmpty() && skip.test(relative)) {
              return FileVisitResult.SKIP_SUBTREE;
            }
            Files.createDirectories(to.resolve(relative.toString()));
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
              throws IOException {
            Path relative = from.relativize(file);
            if (attrs.isRegularFile() && !isDesktopFile(name(relative)) && !skip.test(relative)) {
              Path target = to.resolve(relative.toString());
              Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
              if (Files.isExecutable(file)) {
                makeExecutable(target);
              }
            }
            return FileVisitResult.CONTINUE;
          }
        });
  }

  /**
   * Whether a file is one a desktop leaves in the folders it shows rather than part of the tree:
   * macOS's {@code .DS_Store} and the {@code ._} files it writes beside others on volumes without
   * extended attributes, and Windows's {@code Thumbs.db}, {@code ehthumbs.db} and {@code
   * desktop.ini}, in any case.
   *
   * @param name the file's name
   * @return whether {@link #copy} leaves it out
   */
  static boolean isDesktopFile(String name) {
    return name.startsWith("._") || DESKTOP_FILES.contains(name.toLowerCase(Locale.ROOT));
  }

  /**
   * Sets a file's executable bit, where the file system has one.
   *
   * @param file the file
   * @throws IOException if the permissions can't be changed
   */
  public static void makeExecutable(Path file) throws IOException {
    if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
      Set<PosixFilePermission> permissions = new HashSet<>(Files.getPosixFilePermissions(file));
      permissions.addAll(
          EnumSet.of(
              PosixFilePermission.OWNER_EXECUTE,
              PosixFilePermission.GROUP_EXECUTE,
              PosixFilePermission.OTHERS_EXECUTE));
      Files.setPosixFilePermissions(file, permissions);
    }
  }

  /**
   * A path's last name.
   *
   * @param path a path with at least one name
   * @return the name, as text
   * @throws IllegalArgumentException if the path is a root
   */
  public static String name(Path path) {
    Path name = path.getFileName();
    if (name == null) {
      throw new IllegalArgumentException(path + " has no name.");
    }
    return name.toString();
  }

  /**
   * Deletes a tree, links included, without following them.
   *
   * @param directory the directory; a missing one is fine
   * @throws IOException if something can't be deleted
   */
  public static void delete(Path directory) throws IOException {
    if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    Files.walkFileTree(
        directory,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
              throws IOException {
            deleteFile(file);
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path dir, IOException error)
              throws IOException {
            if (error != null) {
              throw error;
            }
            Files.delete(dir);
            return FileVisitResult.CONTINUE;
          }
        });
  }

  /** Deletes a file, clearing the read-only flag Windows keeps on Git's pack files if it blocks. */
  private static void deleteFile(Path file) throws IOException {
    try {
      Files.delete(file);
    } catch (AccessDeniedException e) {
      if (!file.toFile().setWritable(true)) {
        throw e;
      }
      Files.delete(file);
    }
  }
}
