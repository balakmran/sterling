package dev.balakmran.sterling.internal;

/**
 * Finds the lines a field's declaration covers, from the line it starts on.
 *
 * <p>NullAway names a field by the line its declaration starts on, which is its first annotation's.
 * The type, the name and the initializer can be on later lines.
 */
final class FieldLines {
  private FieldLines() {}

  /**
   * The last line of the declaration that starts on a line: the one with the first semicolon
   * outside brackets, comments and literals.
   *
   * @param source the Java source
   * @param first the declaration's first line, as the compiler numbers it
   * @return the last line's number, or {@code first} when no declaration ends after it
   */
  static int last(SourceLines source, int first) {
    int lines = source.text().size();
    int line = 0;
    while (line < lines && source.number(line) < first) {
      line++;
    }
    if (line == lines) {
      return first;
    }
    String code = source.text().getString(line, lines, false);
    int end = semicolon(code);
    if (end < 0) {
      return first;
    }
    for (int i = 0; i < end; i++) {
      if (code.charAt(i) == '\n') {
        line++;
      }
    }
    return source.number(line);
  }

  private static int semicolon(String code) {
    int depth = 0;
    int i = 0;
    while (i < code.length()) {
      switch (code.charAt(i)) {
        case '(', '[', '{' -> depth++;
        case ')', ']', '}' -> depth--;
        case ';' -> {
          if (depth == 0) {
            return i;
          }
        }
        default -> {}
      }
      // The first line was inside something that ends here, so no declaration starts on it.
      if (depth < 0) {
        return -1;
      }
      i = next(code, i);
    }
    return -1;
  }

  // The index after a character, or after the whole comment or literal that starts with it.
  private static int next(String code, int at) {
    if (code.startsWith("//", at)) {
      return after(code, "\n", at + 2);
    }
    if (code.startsWith("/*", at)) {
      return after(code, "*/", at + 2);
    }
    if (code.startsWith("\"\"\"", at)) {
      return afterLiteral(code, "\"\"\"", at + 3);
    }
    char c = code.charAt(at);
    return c == '"' || c == '\'' ? afterLiteral(code, String.valueOf(c), at + 1) : at + 1;
  }

  private static int after(String code, String end, int from) {
    int at = code.indexOf(end, from);
    return at < 0 ? code.length() : at + end.length();
  }

  private static int afterLiteral(String code, String end, int from) {
    int i = from;
    while (i < code.length() && !code.startsWith(end, i)) {
      i += code.charAt(i) == '\\' ? 2 : 1;
    }
    return Math.min(i + end.length(), code.length());
  }
}
