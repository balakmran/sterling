package dev.balakmran.sterling.internal;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Reads what a compilation wrote: which class files changed, and the source each came from.
 *
 * <p>An incremental compilation reports only what it recompiles, so Sterling replaces the findings
 * of the sources behind the class files it rewrote.
 */
final class ClassFiles {
  private ClassFiles() {}

  /**
   * Each class file under a directory, with its size and modification time.
   *
   * @param classes the compilation's destination directory, which may not exist
   * @return the stamp of each class file, keyed by its path relative to the directory with {@code
   *     /} separators
   */
  static Map<String, String> stamps(Path classes) {
    Map<String, String> stamps = new TreeMap<>();
    if (!Files.isDirectory(classes)) {
      return stamps;
    }
    try (Stream<Path> files = Files.walk(classes)) {
      for (Path file : (Iterable<Path>) files::iterator) {
        if (Files.isRegularFile(file) && String.valueOf(file.getFileName()).endsWith(".class")) {
          String stamp = Files.size(file) + ":" + Files.getLastModifiedTime(file).toInstant();
          stamps.put(relative(classes, file), stamp);
        }
      }
    } catch (IOException e) {
      throw FileErrors.of("Couldn't list the classes in " + classes, e);
    }
    return stamps;
  }

  /**
   * The package-relative path of the source a class file was compiled from, such as {@code
   * com/example/Foo.java}, from its class name and {@code SourceFile} attribute.
   *
   * @param file the class file
   * @return the path, or empty when the class has no {@code SourceFile} attribute or can't be read
   */
  static Optional<String> sourcePath(Path file) {
    try {
      return sourcePath(Files.readAllBytes(file));
    } catch (IOException e) {
      return Optional.empty();
    }
  }

  /**
   * The package-relative path of the source a class was compiled from.
   *
   * @param bytes the class file's bytes
   * @return the path, or empty when there is no {@code SourceFile} attribute or the bytes aren't a
   *     class file
   */
  static Optional<String> sourcePath(byte[] bytes) {
    try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
      if (in.readInt() != 0xCAFEBABE) {
        return Optional.empty();
      }
      in.readUnsignedShort();
      in.readUnsignedShort();
      int count = in.readUnsignedShort();
      String[] utf8 = new String[count];
      int[] classNames = new int[count];
      for (int i = 1; i < count; i++) {
        int tag = in.readUnsignedByte();
        switch (tag) {
          case 1 -> utf8[i] = in.readUTF();
          case 7 -> classNames[i] = in.readUnsignedShort();
          case 8, 16, 19, 20 -> in.skipNBytes(2);
          case 15 -> in.skipNBytes(3);
          case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipNBytes(4);
          case 5, 6 -> {
            in.skipNBytes(8);
            i++;
          }
          default -> {
            return Optional.empty();
          }
        }
      }
      in.readUnsignedShort();
      String className = utf8[classNames[in.readUnsignedShort()]];
      in.readUnsignedShort();
      in.skipNBytes(2L * in.readUnsignedShort());
      for (int members = 0; members < 2; members++) {
        int memberCount = in.readUnsignedShort();
        for (int m = 0; m < memberCount; m++) {
          in.skipNBytes(6);
          skipAttributes(in);
        }
      }
      int attributes = in.readUnsignedShort();
      for (int a = 0; a < attributes; a++) {
        String name = utf8[in.readUnsignedShort()];
        int length = in.readInt();
        if ("SourceFile".equals(name)) {
          String source = utf8[in.readUnsignedShort()];
          if (className == null || source == null) {
            return Optional.empty();
          }
          int slash = className.lastIndexOf('/');
          return Optional.of(slash < 0 ? source : className.substring(0, slash + 1) + source);
        }
        in.skipNBytes(Integer.toUnsignedLong(length));
      }
      return Optional.empty();
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  private static void skipAttributes(DataInputStream in) throws IOException {
    int count = in.readUnsignedShort();
    for (int a = 0; a < count; a++) {
      in.readUnsignedShort();
      in.skipNBytes(Integer.toUnsignedLong(in.readInt()));
    }
  }

  /**
   * A path relative to a directory, with {@code /} separators.
   *
   * @param base the directory
   * @param file a file under it
   * @return the relative path
   */
  static String relative(Path base, Path file) {
    return base.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/");
  }

  /**
   * A file's SHA-256, in hex.
   *
   * @param file the file
   * @return the hash, or an empty string when the file can't be read
   */
  static String hash(Path file) {
    try {
      return hash(Files.readAllBytes(file));
    } catch (IOException e) {
      return "";
    }
  }

  /**
   * The SHA-256 of some bytes, in hex.
   *
   * @param bytes the bytes
   * @return the hash
   */
  static String hash(byte[] bytes) {
    try {
      StringBuilder hex = new StringBuilder();
      for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
        hex.append(String.format("%02x", b));
      }
      return hex.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Every JVM has SHA-256", e);
    }
  }

  /**
   * Reads a file of {@code key\tvalue} lines, or nothing when it's missing.
   *
   * @param file the file
   * @return the entries
   */
  static Map<String, String> readMap(Path file) {
    Map<String, String> map = new TreeMap<>();
    if (!Files.isRegularFile(file)) {
      return map;
    }
    try {
      for (String row : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        int tab = row.indexOf('\t');
        if (tab > 0) {
          map.put(row.substring(0, tab), row.substring(tab + 1));
        }
      }
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read " + file, e);
    }
    return map;
  }

  /**
   * Writes {@code key\tvalue} lines, sorted, with {@code \n} line endings.
   *
   * @param file the file, replaced if it exists
   * @param map the entries; neither keys nor values may hold a tab or a line break
   */
  static void writeMap(Path file, Map<String, String> map) {
    StringBuilder text = new StringBuilder();
    new TreeMap<>(map).forEach((k, v) -> text.append(k).append('\t').append(v).append('\n'));
    try {
      Path parent = file.toAbsolutePath().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(file, text, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't write " + file, e);
    }
  }
}
