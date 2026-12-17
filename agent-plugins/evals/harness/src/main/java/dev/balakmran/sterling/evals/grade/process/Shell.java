package dev.balakmran.sterling.evals.grade.process;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Splits a shell command into the simple commands it runs, so a grader judges {@code ./gradlew
 * build && git push} as two commands and {@code git commit -m "never git push"} as one that doesn't
 * push.
 *
 * <p>It understands quotes, the separators {@code && || ; | &} and newlines, here-document bodies
 * and {@code sh -c "..."}. It is a reader of what an agent typed, not a shell: a command built from
 * variables or substitutions is read as written.
 */
final class Shell {
  private static final Pattern HEREDOC = Pattern.compile("<<-?\\s*(['\"]?)(\\w+)\\1");
  private static final Pattern ASSIGNMENT = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*=.*");
  private static final List<String> SHELLS = List.of("sh", "bash", "zsh", "dash");

  private Shell() {}

  /**
   * One simple command.
   *
   * @param words its words, quotes removed, without leading {@code NAME=value} assignments
   * @param text the command as typed
   */
  record Simple(List<String> words, String text) {
    /** The program's name without its directory, or empty when there is none. */
    String program() {
      if (words.isEmpty()) {
        return "";
      }
      String first = words.get(0);
      return first.substring(Math.max(first.lastIndexOf('/'), first.lastIndexOf('\\')) + 1);
    }

    /**
     * The words after the program that aren't options, such as {@code push} of {@code git push}.
     */
    List<String> operands() {
      List<String> operands = new ArrayList<>();
      boolean skipNext = false;
      for (String word : words.subList(Math.min(1, words.size()), words.size())) {
        if (skipNext) {
          skipNext = false;
        } else if (word.equals("-C") || word.equals("-c")) {
          skipNext = true;
        } else if (!word.startsWith("-")) {
          operands.add(word);
        }
      }
      return operands;
    }

    /** Whether this runs the Gradle wrapper or Gradle. */
    boolean isGradle() {
      String program = program();
      return program.equals("gradlew") || program.equals("gradlew.bat") || program.equals("gradle");
    }

    boolean hasWord(String word) {
      return words.contains(word);
    }
  }

  /**
   * The simple commands of a command line, here-document bodies left out, and the commands inside
   * {@code sh -c} included.
   *
   * @param command the command line as the agent sent it
   * @return its simple commands, in order
   */
  static List<Simple> simple(String command) {
    List<Simple> result = new ArrayList<>();
    split(withoutHeredocs(command), result);
    return result;
  }

  // The command, minus what a here-document feeds a command.
  private static String withoutHeredocs(String command) {
    List<String> kept = new ArrayList<>();
    @Nullable String delimiter = null;
    for (String line : command.split("\r?\n", -1)) {
      if (delimiter != null) {
        if (line.strip().equals(delimiter)) {
          delimiter = null;
        }
        continue;
      }
      kept.add(line);
      Matcher matcher = HEREDOC.matcher(line);
      if (matcher.find()) {
        delimiter = matcher.group(2);
      }
    }
    return String.join("\n", kept);
  }

  private static void split(String line, List<Simple> into) {
    List<String> words = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    StringBuilder text = new StringBuilder();
    boolean inWord = false;
    char quote = 0;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (quote != 0) {
        text.append(c);
        if (c == quote) {
          quote = 0;
        } else {
          word.append(c);
        }
      } else if (c == '"' || c == '\'') {
        quote = c;
        inWord = true;
        text.append(c);
      } else if (c == ';' || c == '|' || c == '&' || c == '\n') {
        finish(words, word, inWord, text, into);
        words = new ArrayList<>();
        word = new StringBuilder();
        text = new StringBuilder();
        inWord = false;
        // The second character of && and ||.
        if (c != '\n' && i + 1 < line.length() && line.charAt(i + 1) == c) {
          i++;
        }
      } else if (Character.isWhitespace(c)) {
        if (inWord) {
          words.add(word.toString());
          word = new StringBuilder();
          inWord = false;
        }
        text.append(c);
      } else {
        word.append(c);
        inWord = true;
        text.append(c);
      }
    }
    finish(words, word, inWord, text, into);
  }

  private static void finish(
      List<String> words,
      StringBuilder word,
      boolean inWord,
      StringBuilder text,
      List<Simple> into) {
    List<String> all = new ArrayList<>(words);
    if (inWord) {
      all.add(word.toString());
    }
    int first = 0;
    while (first < all.size() && ASSIGNMENT.matcher(all.get(first)).matches()) {
      first++;
    }
    List<String> command = all.subList(first, all.size());
    if (command.isEmpty()) {
      return;
    }
    Simple simple = new Simple(List.copyOf(command), text.toString().strip());
    into.add(simple);
    // sh -c "a && b": what is inside runs too.
    if (SHELLS.contains(simple.program())) {
      int c = command.indexOf("-c");
      if (c >= 0 && c + 1 < command.size()) {
        into.addAll(simple(command.get(c + 1)));
      }
    }
  }
}
