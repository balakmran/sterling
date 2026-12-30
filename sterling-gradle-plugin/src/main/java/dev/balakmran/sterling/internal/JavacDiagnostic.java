package dev.balakmran.sterling.internal;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The first line of a diagnostic javac prints, such as {@code /src/A.java:5: warning: [NullAway]
 * dereferenced expression}.
 *
 * <p>The lines below it, the source line and the caret, carry no path. javac prints its words for
 * {@code error} and {@code warning} in the JVM's locale, and has German, Japanese and Simplified
 * Chinese besides English; every other locale prints English. All four are recognised, since a
 * warning this misses wouldn't fail a compilation while {@code warningsAsErrors} is on.
 *
 * @param path the source file as javac printed it
 * @param line the 1-based line
 * @param error whether javac called it an error rather than a warning
 * @param key the bracketed key that starts the message, such as {@code NullAway} or {@code
 *     removal}, or null when there is none
 * @param message the rest of the line, without the key
 */
record JavacDiagnostic(String path, int line, boolean error, @Nullable String key, String message) {

  // javac's words in its English, German, Japanese and Simplified Chinese resources.
  private static final String ERROR = "error|Fehler|\u30a8\u30e9\u30fc|\u9519\u8bef";
  private static final String WARNING = "warning|Warnung|\u8b66\u544a";

  // Anchored on the ".java:<line>: " part, so a Windows drive letter doesn't end the path. DOTALL,
  // as a message may quote a character such as U+2028, which "." doesn't match without it. Nine
  // digits always fit an int.
  private static final Pattern LINE =
      Pattern.compile(
          "(.+?\\.java):(\\d{1,9}): (?:(" + ERROR + ")|" + WARNING + "): (.*)", Pattern.DOTALL);
  private static final Pattern KEY =
      Pattern.compile("\\[([A-Za-z][A-Za-z0-9_.-]*)\\] (.*)", Pattern.DOTALL);
  private static final Pattern JAVAC_KEY = Pattern.compile("[a-z][a-z0-9-]*");

  /**
   * Reads one printed line.
   *
   * @param text the line, without its line break
   * @return the diagnostic, or empty when the line isn't the first of one
   */
  static Optional<JavacDiagnostic> parse(String text) {
    Matcher matcher = LINE.matcher(text);
    if (!matcher.matches()) {
      return Optional.empty();
    }
    String rest = matcher.group(4);
    Matcher key = KEY.matcher(rest);
    boolean keyed = key.matches();
    return Optional.of(
        new JavacDiagnostic(
            matcher.group(1),
            Integer.parseInt(matcher.group(2)),
            matcher.group(3) != null,
            keyed ? key.group(1) : null,
            keyed ? key.group(2) : rest));
  }

  /**
   * The tool that reported it, from its key.
   *
   * <p>A lowercase key such as {@code removal} is a javac lint key, and no key at all is javac's
   * own; NullAway's two checks are NullAway's; any other key is an Error Prone check.
   *
   * @return {@code javac}, {@code NullAway} or {@code ErrorProne}
   */
  String tool() {
    if (key == null || JAVAC_KEY.matcher(key).matches()) {
      return "javac";
    }
    if (key.equals("NullAway") || key.equals("RequireExplicitNullMarking")) {
      return "NullAway";
    }
    return "ErrorProne";
  }
}
