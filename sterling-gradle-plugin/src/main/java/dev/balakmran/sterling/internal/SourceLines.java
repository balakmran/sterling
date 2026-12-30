package dev.balakmran.sterling.internal;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.eclipse.jgit.diff.RawText;

/**
 * A source file's lines, in a form JGit can compare, with the number its compiler gives each.
 *
 * <p>JGit splits lines at line feeds only, but javac, Kotlin and Scala also end one at a carriage
 * return that no line feed follows. So {@code \r\r\n} ends two lines for them, the second one
 * empty. It's still a single line ending here, or changing it to {@code \n} would look like a
 * deleted line; only the numbers count the empty one. Groovy ends lines at line feeds alone.
 *
 * <p>UTF-16 sources are recognised by a byte order mark, or by the zero byte in their first
 * character, and compared as UTF-8.
 */
final class SourceLines {
  private final RawText text;
  // One for each line, and one more for the line that would follow the last.
  private final int[] numbers;

  private SourceLines(RawText text, int[] numbers) {
    this.text = text;
    this.numbers = numbers;
  }

  /**
   * Splits a file into lines.
   *
   * @param path the file's path, whose suffix names its language
   * @param content the file's bytes
   * @return its lines
   */
  static SourceLines of(String path, byte[] content) {
    byte[] source = toUtf8(content);
    boolean feedsOnly = path.endsWith(".groovy");
    byte[] text = new byte[source.length];
    int length = 0;
    int[] numbers = new int[maxLines(source) + 1];
    numbers[0] = 1;
    int count = 0;
    int number = 1;
    int i = 0;
    while (i < source.length) {
      int ending = feedsOnly ? feed(source, i) : ending(source, i);
      if (ending == 0) {
        text[length++] = source[i++];
        continue;
      }
      text[length++] = '\n';
      // Of a run of carriage returns before a line feed, only the last doesn't end its own line.
      number += Math.max(1, ending - 1);
      numbers[++count] = number;
      i += ending;
    }
    if (length > 0 && text[length - 1] != '\n') {
      numbers[++count] = number + 1;
    }
    return new SourceLines(
        new RawText(Arrays.copyOf(text, length)), Arrays.copyOf(numbers, count + 1));
  }

  private static int maxLines(byte[] source) {
    int lines = 1;
    for (byte b : source) {
      if (b == '\n' || b == '\r') {
        lines++;
      }
    }
    return lines;
  }

  private static int feed(byte[] source, int at) {
    return source[at] == '\n' ? 1 : 0;
  }

  // The length of the line ending at an index, or 0 when there's none.
  private static int ending(byte[] source, int at) {
    int end = at;
    while (end < source.length && source[end] == '\r') {
      end++;
    }
    if (end < source.length && source[end] == '\n') {
      return end + 1 - at;
    }
    return end > at ? 1 : 0;
  }

  private static byte[] toUtf8(byte[] content) {
    if (content.length < 2) {
      return content;
    }
    int first = content[0] & 0xff;
    int second = content[1] & 0xff;
    Charset charset;
    if ((first == 0xfe && second == 0xff) || (first == 0 && second != 0)) {
      charset = StandardCharsets.UTF_16BE;
    } else if ((first == 0xff && second == 0xfe) || (first != 0 && second == 0)) {
      charset = StandardCharsets.UTF_16LE;
    } else {
      return content;
    }
    return new String(content, charset).getBytes(StandardCharsets.UTF_8);
  }

  /** The lines, each ended by a line feed. */
  RawText text() {
    return text;
  }

  /**
   * The number the compiler gives a line.
   *
   * @param index the line's index in {@link #text()}, or the number of lines there for the one that
   *     would follow the last
   * @return its number, 1-based
   */
  int number(int index) {
    return numbers[index];
  }

  /**
   * These lines, numbered as in another version of the file that differs in its line endings.
   *
   * @param other the other version
   * @return the lines with the other's numbers, or unchanged if it has more or fewer lines
   */
  SourceLines numberedAs(SourceLines other) {
    return numbers.length == other.numbers.length ? new SourceLines(text, other.numbers) : this;
  }
}
