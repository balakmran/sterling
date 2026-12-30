package dev.balakmran.sterling.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * One entry of a module's findings file, {@code build/sterling/findings.json}.
 *
 * <p>Sterling keeps the findings of each task in a tab-separated file under {@code build/sterling/}
 * until {@code stlFindings} writes them as JSON: Sterling has no JSON reader, and adding a library
 * would put it on every consumer's build classpath.
 *
 * @param tool {@code ErrorProne}, {@code NullAway}, {@code javac}, {@code SpotBugs} or {@code
 *     JaCoCo}
 * @param rule the check, lint key, bug pattern or counter, or null when there is none
 * @param severity {@code error} when it fails the gate, {@code warning} when it doesn't
 * @param file the source file relative to the module directory with {@code /} separators, or
 *     absolute outside it; null when there is none
 * @param line the 1-based line, or null
 * @param message what's wrong
 * @param task the path of the task that ran the tool
 * @param newCode whether it's on code changed since the tool's {@code newCodeFrom}; null while
 *     that's not set or not known
 */
record FileFinding(
    String tool,
    @Nullable String rule,
    String severity,
    @Nullable String file,
    @Nullable Integer line,
    String message,
    String task,
    @Nullable Boolean newCode) {

  /** The order of the findings file: by file, line, tool, rule and message, nulls last. */
  static final Comparator<FileFinding> ORDER =
      Comparator.comparing(FileFinding::file, Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparing(FileFinding::line, Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparing(FileFinding::tool)
          .thenComparing(FileFinding::rule, Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparing(FileFinding::message)
          .thenComparing(FileFinding::severity)
          .thenComparing(FileFinding::task);

  private static final String NULL = "\\N";

  /**
   * A finding whose age isn't known.
   *
   * @param tool the tool
   * @param rule the rule, or null
   * @param severity {@code error} or {@code warning}
   * @param file the source file, or null
   * @param line the line, or null
   * @param message what's wrong
   * @param task the task's path
   */
  FileFinding(
      String tool,
      @Nullable String rule,
      String severity,
      @Nullable String file,
      @Nullable Integer line,
      String message,
      String task) {
    this(tool, rule, severity, file, line, message, task, null);
  }

  /**
   * The same finding, judged by whether it's on new code.
   *
   * @param severity its severity now
   * @param newCode whether it's on new code, or null when that isn't known
   * @return the finding
   */
  FileFinding judged(String severity, @Nullable Boolean newCode) {
    return new FileFinding(tool, rule, severity, file, line, message, task, newCode);
  }

  /**
   * The same finding in another file.
   *
   * @param file the source file
   * @return the finding
   */
  FileFinding in(String file) {
    return new FileFinding(tool, rule, severity, file, line, message, task, newCode);
  }

  /**
   * The finding as one tab-separated line, without the line break.
   *
   * @return the fields in declaration order, escaped; {@code newCode} only when it's known, so
   *     compile findings keep the fields an older Sterling reads
   */
  String toRow() {
    String row =
        String.join(
            "\t",
            escape(tool),
            escape(rule),
            escape(severity),
            escape(file),
            line == null ? NULL : line.toString(),
            escape(message),
            escape(task));
    return newCode == null ? row : row + "\t" + newCode;
  }

  /**
   * Reads a line {@link #toRow} wrote.
   *
   * @param row the line
   * @return the finding
   * @throws IllegalArgumentException if the line has neither seven nor eight fields
   */
  static FileFinding fromRow(String row) {
    String[] fields = row.split("\t", -1);
    if (fields.length != 7 && fields.length != 8) {
      throw new IllegalArgumentException("Not a finding: " + row);
    }
    String line = unescape(fields[4]);
    return new FileFinding(
        required(fields[0]),
        unescape(fields[1]),
        required(fields[2]),
        unescape(fields[3]),
        line == null ? null : Integer.valueOf(line),
        required(fields[5]),
        required(fields[6]),
        fields.length == 8 ? Boolean.valueOf(fields[7]) : null);
  }

  /**
   * The finding as the findings file holds it.
   *
   * @return its fields as JSON keys, in declaration order, without {@code newCode}, which comes
   *     after a key {@link FindingsTask} adds
   */
  Map<String, Object> toJson() {
    Map<String, Object> json = new LinkedHashMap<>();
    json.put("tool", tool);
    json.put("rule", rule);
    json.put("severity", severity);
    json.put("file", file);
    json.put("line", line);
    json.put("message", message);
    json.put("task", task);
    return json;
  }

  /**
   * Reads a file of rows, or nothing when it's missing.
   *
   * @param file the file
   * @return its findings, in file order
   */
  static List<FileFinding> read(Path file) {
    if (!Files.isRegularFile(file)) {
      return List.of();
    }
    try {
      List<FileFinding> findings = new ArrayList<>();
      for (String row : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        if (!row.isEmpty()) {
          findings.add(fromRow(row));
        }
      }
      return List.copyOf(findings);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read " + file, e);
    }
  }

  /**
   * Writes findings as rows, sorted, with {@code \n} line endings.
   *
   * @param file the file, replaced if it exists
   * @param findings the findings
   */
  static void write(Path file, Collection<FileFinding> findings) {
    StringBuilder text = new StringBuilder();
    findings.stream().sorted(ORDER).forEach(finding -> text.append(finding.toRow()).append('\n'));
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

  private static String escape(@Nullable String value) {
    if (value == null) {
      return NULL;
    }
    StringBuilder out = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '\t' -> out.append("\\t");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        default -> out.append(c);
      }
    }
    return out.toString();
  }

  private static @Nullable String unescape(String field) {
    if (field.equals(NULL)) {
      return null;
    }
    StringBuilder out = new StringBuilder(field.length());
    for (int i = 0; i < field.length(); i++) {
      char c = field.charAt(i);
      if (c == '\\' && i + 1 < field.length()) {
        char next = field.charAt(++i);
        out.append(
            switch (next) {
              case 't' -> '\t';
              case 'n' -> '\n';
              case 'r' -> '\r';
              default -> next;
            });
      } else {
        out.append(c);
      }
    }
    return out.toString();
  }

  private static String required(String field) {
    String value = unescape(field);
    if (value == null) {
      throw new IllegalArgumentException("A required field is null");
    }
    return value;
  }
}
