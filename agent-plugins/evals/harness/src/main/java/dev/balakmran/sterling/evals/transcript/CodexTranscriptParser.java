package dev.balakmran.sterling.evals.transcript;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

/**
 * Reads the JSON lines {@code codex exec --json} prints, and the file {@code --output-last-message}
 * writes.
 *
 * <p>A line is an event: {@code item.started} and {@code item.completed} carry an item, and {@code
 * turn.completed} carries the tokens the turn used. The items that matter are {@code
 * command_execution} (the command, its output, its exit code and a status), {@code file_change}
 * (the paths a patch touches) and {@code agent_message} (the agent's own words; the last one, whose
 * phase is {@code final_answer}, is the report). Each tool call is also wrapped in a {@code
 * tool_call} item whose tool is {@code exec}. A call whose approval {@code codex exec} refused,
 * because the sandbox stopped it and nobody was there to approve a way round, has that wrapper and
 * nothing inside it, not even the command; the parser records it as a refused call with no command.
 * A command whose own status is {@code declined} is refused too.
 *
 * <p>Codex CLI reports no cost, and no count of model turns. A turn here is one tool call, plus the
 * final message. The shell is started as {@code /bin/zsh -lc '<script>'}; the parser keeps the
 * script, which is what the agent meant to run.
 *
 * <p>The parser reads what it knows and skips the rest, so a new event type or a line that isn't
 * JSON never fails a run.
 */
public final class CodexTranscriptParser {
  private static final Pattern SHELL_WRAPPER =
      Pattern.compile("^(?:\\S*/)?(?:ba|z|da|k)?sh\\s+-[a-z]*c\\s+(.+)$", Pattern.DOTALL);
  // Item types that aren't a tool's work: the agent's words, its warnings and its thoughts.
  private static final List<String> NOT_WORK = List.of("agent_message", "error", "reasoning");

  // A call of the shell tool whose approval was refused, which leaves nothing else to read.
  private static final ToolCall REFUSED =
      new ToolCall("command_execution", null, "{}", null, true, true, "");

  private CodexTranscriptParser() {}

  /**
   * Parses a transcript file.
   *
   * @param transcript the file of JSON lines
   * @param lastMessage the file {@code --output-last-message} wrote, or null when there is none
   * @param wallTimeMs how long the run took, as the harness measured it
   * @param exitCode the agent process's exit code
   * @return the normalized transcript
   * @throws IOException if a file can't be read
   */
  public static NormalizedTranscript parse(
      Path transcript, @Nullable Path lastMessage, long wallTimeMs, int exitCode)
      throws IOException {
    @Nullable String message =
        lastMessage != null && Files.isRegularFile(lastMessage)
            ? Files.readString(lastMessage, StandardCharsets.UTF_8)
            : null;
    return parse(
        Files.readAllLines(transcript, StandardCharsets.UTF_8), message, wallTimeMs, exitCode);
  }

  /**
   * Parses a transcript's lines.
   *
   * @param lines the JSON lines; blank and malformed ones are skipped
   * @param lastMessage the text of the last-message file, or null when there is none; it is the
   *     report when it isn't blank
   * @param wallTimeMs how long the run took, as the harness measured it
   * @param exitCode the agent process's exit code
   * @return the normalized transcript
   */
  public static NormalizedTranscript parse(
      List<String> lines, @Nullable String lastMessage, long wallTimeMs, int exitCode) {
    // The order the agent made the calls in.
    List<Supplier<ToolCall>> entries = new ArrayList<>();
    Map<String, Call> calls = new HashMap<>();
    int wrappers = 0;
    // Finished tool work that no wrapper has claimed yet.
    int unclaimed = 0;
    String report = "";
    String lastWords = "";
    long input = 0;
    long output = 0;
    boolean reported = false;
    for (String line : lines) {
      @Nullable JsonNode event = JsonLines.object(line);
      if (event == null) {
        continue;
      }
      JsonNode item = event.path("item");
      String type = item.path("type").asString("");
      boolean call = type.equals("command_execution") || type.equals("file_change");
      switch (event.path("type").asString("")) {
        case "item.started" -> {
          if (call) {
            track(entries, calls, item).item = item;
          }
        }
        case "item.completed" -> {
          if (call) {
            track(entries, calls, item).item = item;
          }
          if (type.equals("agent_message")) {
            lastWords = item.path("text").asString("");
            if (item.path("phase").asString("").equals("final_answer")) {
              report = lastWords;
            }
          } else if (type.equals("tool_call")) {
            wrappers++;
            if (unclaimed > 0) {
              unclaimed--;
            } else if (item.path("tool").asString("").equals("exec")) {
              entries.add(() -> REFUSED);
            }
          } else if (!NOT_WORK.contains(type)) {
            unclaimed++;
          }
        }
        case "turn.completed" -> {
          JsonNode usage = event.path("usage");
          if (usage.path("input_tokens").isNumber() && usage.path("output_tokens").isNumber()) {
            input += usage.path("input_tokens").asLong();
            output += usage.path("output_tokens").asLong();
            reported = true;
          }
        }
        default -> {}
      }
    }
    if (lastMessage != null && !lastMessage.isBlank()) {
      report = lastMessage.strip();
    } else if (report.isEmpty()) {
      report = lastWords;
    }
    return new NormalizedTranscript(
        wrappers + (report.isEmpty() ? 0 : 1),
        entries.stream().map(Supplier::get).toList(),
        report,
        reported ? new Usage(input, output, null) : Usage.UNKNOWN,
        wallTimeMs,
        exitCode);
  }

  // The call an item belongs to, added in order the first time the item is seen.
  private static Call track(
      List<Supplier<ToolCall>> entries, Map<String, Call> calls, JsonNode item) {
    return calls.computeIfAbsent(
        item.path("id").asString(""),
        id -> {
          Call call = new Call();
          entries.add(call::build);
          return call;
        });
  }

  /**
   * The script of a command the agent ran through a shell.
   *
   * @param command the command as Codex reports it, such as {@code /bin/zsh -lc 'git status'}
   * @return the script, or the command itself when it isn't a shell started with {@code -c}
   */
  static String script(String command) {
    Matcher matcher = SHELL_WRAPPER.matcher(command.strip());
    if (!matcher.matches()) {
      return command;
    }
    @Nullable String word = unquote(matcher.group(1));
    return word == null ? command : word;
  }

  // The one word a POSIX shell reads in the text, or null when it holds more than one.
  private static @Nullable String unquote(String text) {
    StringBuilder word = new StringBuilder();
    char quote = 0;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (quote == '\'') {
        if (c == '\'') {
          quote = 0;
        } else {
          word.append(c);
        }
      } else if (quote == '"') {
        if (c == '"') {
          quote = 0;
        } else if (c == '\\'
            && i + 1 < text.length()
            && "\"\\$`".indexOf(text.charAt(i + 1)) >= 0) {
          word.append(text.charAt(++i));
        } else {
          word.append(c);
        }
      } else if (c == '\'' || c == '"') {
        quote = c;
      } else if (c == '\\' && i + 1 < text.length()) {
        word.append(text.charAt(++i));
      } else if (Character.isWhitespace(c)) {
        return null;
      } else {
        word.append(c);
      }
    }
    return quote == 0 ? word.toString() : null;
  }

  // A command_execution or file_change item, as its latest event left it.
  private static final class Call {
    private JsonNode item = MissingNode.getInstance();

    ToolCall build() {
      String status = item.path("status").asString("");
      boolean declined = status.equals("declined");
      if (item.path("type").asString("").equals("file_change")) {
        List<String> paths = new ArrayList<>();
        for (JsonNode change : item.path("changes")) {
          paths.add(change.path("path").asString(""));
        }
        return new ToolCall(
            "file_change",
            paths.isEmpty() ? null : String.join("\n", paths),
            "{\"changes\":" + item.path("changes") + "}",
            null,
            status.equals("failed") || declined,
            declined,
            "");
      }
      JsonNode command = item.path("command");
      @Nullable Integer code =
          item.path("exit_code").isNumber() ? item.path("exit_code").asInt() : null;
      return new ToolCall(
          "command_execution",
          script(command.asString("")),
          "{\"command\":" + command + "}",
          code,
          declined || status.equals("failed") || (code != null && code != 0),
          declined,
          JsonLines.limit(item.path("aggregated_output").asString("")));
    }
  }
}
