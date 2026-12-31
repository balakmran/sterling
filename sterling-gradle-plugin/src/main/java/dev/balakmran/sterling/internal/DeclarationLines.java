package dev.balakmran.sterling.internal;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The lines of a declaration or a statement: a field's whole one, or a method's up to its body.
 *
 * <p>NullAway reports a field, a method, an assignment or a return by one of its lines, such as the
 * name's or the first. The line that caused the finding, such as an annotation's or the last branch
 * of a {@code switch}, can be another of them.
 *
 * @param first the line it starts on, after any comments before it
 * @param last the line it ends on
 */
record DeclarationLines(int first, int last) {
  /**
   * An open bracket, and the declaration around it, which goes on after the bracket closes when
   * {@code value} is true.
   */
  private record Open(char bracket, int start, boolean value) {}

  /**
   * The lines of the declaration, or the statement, that a line is in.
   *
   * <p>One ends at a semicolon or a brace outside parentheses, comments and literals, but not at a
   * brace in the value of an assignment or a {@code return}: a lambda's body, or a {@code switch}.
   * When several share the line, the result covers them all, except one that only surrounds the
   * others.
   *
   * @param source the Java source
   * @param line a line's number, as the compiler counts
   * @return the lines, or only {@code line} when it's in no declaration
   */
  static DeclarationLines around(SourceLines source, int line) {
    int size = source.text().size();
    String code = size == 0 ? "" : source.text().getString(0, size, false);
    Deque<Open> open = new ArrayDeque<>();
    int first = line;
    int last = line;
    boolean found = false;
    int index = 0;
    int start = -1;
    // Whether what comes now is a value: after a declaration's =, or a return.
    boolean value = false;
    int i = 0;
    while (i < code.length() && (start >= 0 || surrounds(open) || source.number(index) <= line)) {
      char c = code.charAt(i);
      boolean ends = false;
      int next = next(code, i);
      if (start < 0 && c != '}' && !Character.isWhitespace(c) && !isComment(code, i)) {
        start = index;
        value = startsReturn(code, i);
      }
      switch (c) {
        case '(', '[' -> open.push(new Open(c, start, value));
        case '{' -> {
          ends = !inParentheses(open) && !value;
          open.push(new Open(c, start, value));
        }
        case ')', ']' -> {
          if (!open.isEmpty()) {
            open.pop();
          }
        }
        case '=' -> value = value || !inParentheses(open);
        case ';' -> ends = !inParentheses(open);
        default -> {}
      }
      if (ends && start >= 0 && source.number(start) <= line && source.number(index) >= line) {
        // Already found, and starting earlier: it surrounds what was found inside its braces.
        boolean around = found && source.number(start) < first;
        if (!around || source.number(start) == line || source.number(index) == line) {
          first = Math.min(first, source.number(start));
          last = Math.max(last, source.number(index));
          found = true;
        }
      }
      if (c == '}') {
        Open closed = open.isEmpty() ? null : open.pop();
        if (closed != null && (closed.value() || inParentheses(open))) {
          start = closed.start();
          value = closed.value();
        } else {
          start = -1;
          value = false;
        }
      } else if (ends || c == '{') {
        start = -1;
        value = false;
      }
      for (int at = i; at < next; at++) {
        if (code.charAt(at) == '\n') {
          index++;
        }
      }
      i = next;
    }
    return new DeclarationLines(first, last);
  }

  // Whether a brace is open in a value or in parentheses, so its declaration goes on after it.
  private static boolean surrounds(Deque<Open> open) {
    return open.stream().anyMatch(each -> each.value() || each.bracket() != '{');
  }

  private static boolean startsReturn(String code, int at) {
    return code.startsWith("return", at)
        && at + 6 < code.length()
        && !Character.isJavaIdentifierPart(code.charAt(at + 6));
  }

  private static boolean inParentheses(Deque<Open> open) {
    return !open.isEmpty() && open.peek().bracket() != '{';
  }

  private static boolean isComment(String code, int at) {
    return code.startsWith("//", at) || code.startsWith("/*", at);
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
