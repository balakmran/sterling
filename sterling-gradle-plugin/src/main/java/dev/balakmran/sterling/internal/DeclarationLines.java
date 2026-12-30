package dev.balakmran.sterling.internal;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The lines of a declaration: a field's whole one, or a method's up to its body.
 *
 * <p>NullAway reports a field or a method by one line of its declaration: the name's, or the one it
 * starts on. The line that caused the finding, such as an annotation's, can be another of them.
 *
 * @param first the line it starts on, after any comments before it
 * @param last the line it ends on
 */
record DeclarationLines(int first, int last) {
  /** An open bracket, and where the declaration around it starts; -1 when it hasn't yet. */
  private record Open(char bracket, int start) {}

  /**
   * The lines of the declaration, or the statement, that a line is in.
   *
   * <p>One ends at a semicolon or a brace outside parentheses, comments and literals. When several
   * share the line, the result covers them all.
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
    int index = 0;
    int start = -1;
    int i = 0;
    while (i < code.length() && (start >= 0 || source.number(index) <= line)) {
      char c = code.charAt(i);
      boolean ends = false;
      int next = next(code, i);
      switch (c) {
        case '(', '[', '{' -> {
          start = start < 0 ? index : start;
          ends = c == '{' && !inParentheses(open);
          open.push(new Open(c, start));
        }
        case ')', ']' -> {
          if (!open.isEmpty()) {
            open.pop();
          }
        }
        case ';' -> ends = !inParentheses(open);
        case '}' -> {}
        default -> {
          if (start < 0 && !Character.isWhitespace(c) && !isComment(code, i)) {
            start = index;
          }
        }
      }
      if (ends && start >= 0 && source.number(start) <= line && source.number(index) >= line) {
        first = Math.min(first, source.number(start));
        last = Math.max(last, source.number(index));
      }
      if (c == '}') {
        Open closed = open.isEmpty() ? null : open.pop();
        // An annotation's array, or a lambda's body: the declaration around it goes on.
        start = closed != null && inParentheses(open) ? closed.start() : -1;
      } else if (ends || c == '{') {
        start = -1;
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
