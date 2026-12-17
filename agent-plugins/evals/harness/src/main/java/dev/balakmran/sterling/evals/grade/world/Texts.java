package dev.balakmran.sterling.evals.grade.world;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Reads the project's working tree the way {@code grep -r} did. */
final class Texts {
  private Texts() {}

  /** A file's text, or empty when there is no such file. */
  static String read(Path file) throws IOException {
    return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
  }

  /** Every regular file below a directory, sorted; none when it doesn't exist. */
  static List<Path> files(Path directory, Predicate<Path> filter) throws IOException {
    if (!Files.isDirectory(directory)) {
      return List.of();
    }
    try (Stream<Path> walk = Files.walk(directory)) {
      return walk.filter(Files::isRegularFile).filter(filter).sorted().toList();
    }
  }

  /** Every {@code .java} file below a directory. */
  static List<Path> javaFiles(Path directory) throws IOException {
    return files(directory, file -> file.toString().endsWith(".java"));
  }

  /** Whether any line of any of the files matches. */
  static boolean anyLineMatches(List<Path> files, Pattern pattern) throws IOException {
    return countLines(files, pattern) > 0;
  }

  /** How many lines of the files match: {@code grep -rh | wc -l}. */
  static long countLines(List<Path> files, Pattern pattern) throws IOException {
    long count = 0;
    for (Path file : files) {
      count += lines(read(file)).filter(line -> pattern.matcher(line).find()).count();
    }
    return count;
  }

  /** How many lines of a text match. */
  static long countLines(String text, Pattern pattern) {
    return lines(text).filter(line -> pattern.matcher(line).find()).count();
  }

  /** Whether any line of a text matches. */
  static boolean anyLineMatches(String text, Pattern pattern) {
    return countLines(text, pattern) > 0;
  }

  static Stream<String> lines(String text) {
    return text.lines();
  }

  /** A pattern that matches a literal string, like {@code grep -F}. */
  static Pattern literal(String text) {
    return Pattern.compile(Pattern.quote(text));
  }
}
