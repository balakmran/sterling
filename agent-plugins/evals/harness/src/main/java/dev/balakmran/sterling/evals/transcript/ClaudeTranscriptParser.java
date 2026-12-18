package dev.balakmran.sterling.evals.transcript;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Reads the stream of JSON lines {@code claude -p --output-format stream-json --verbose} prints.
 *
 * <p>A line is an event: an {@code assistant} message holds {@code tool_use} blocks, a {@code user}
 * message holds their {@code tool_result} blocks, and the last line, of type {@code result}, has
 * the turn count, the final report, the cost and the permission denials. The parser reads what it
 * knows and skips the rest, so a new event type or a line that isn't JSON never fails a run.
 */
public final class ClaudeTranscriptParser {
  private static final Pattern EXIT_CODE = Pattern.compile("^\\s*Exit code (-?\\d+)");
  // The keys that say what a call acts on, in the order to try them.
  private static final List<String> TARGET_KEYS =
      List.of("command", "file_path", "skill", "path", "pattern", "url");

  private ClaudeTranscriptParser() {}

  /**
   * Parses a transcript file.
   *
   * @param transcript the file of JSON lines
   * @param wallTimeMs how long the run took, as the harness measured it
   * @param exitCode the agent process's exit code
   * @return the normalized transcript
   * @throws IOException if the file can't be read
   */
  public static NormalizedTranscript parse(Path transcript, long wallTimeMs, int exitCode)
      throws IOException {
    return parse(Files.readAllLines(transcript, StandardCharsets.UTF_8), wallTimeMs, exitCode);
  }

  /**
   * Parses a transcript's lines.
   *
   * @param lines the JSON lines; blank and malformed ones are skipped
   * @param wallTimeMs how long the run took, as the harness measured it
   * @param exitCode the agent process's exit code
   * @return the normalized transcript
   */
  public static NormalizedTranscript parse(List<String> lines, long wallTimeMs, int exitCode) {
    // Insertion order is the order the agent made the calls.
    Map<String, Call> calls = new LinkedHashMap<>();
    List<Call> anonymous = new ArrayList<>();
    int assistantMessages = 0;
    String lastText = "";
    @Nullable JsonNode result = null;
    @Nullable String streamError = null;
    for (String line : lines) {
      @Nullable JsonNode event = JsonLines.object(line);
      if (event == null) {
        continue;
      }
      switch (event.path("type").asString("")) {
        case "assistant" -> {
          assistantMessages++;
          for (JsonNode block : event.path("message").path("content")) {
            switch (block.path("type").asString("")) {
              case "tool_use" -> {
                Call call = new Call(block);
                String id = block.path("id").asString("");
                if (id.isEmpty()) {
                  anonymous.add(call);
                } else {
                  calls.put(id, call);
                }
              }
              case "text" -> lastText = block.path("text").asString("");
              default -> {}
            }
          }
        }
        case "user" -> {
          for (JsonNode block : event.path("message").path("content")) {
            if (block.path("type").asString("").equals("tool_result")) {
              @Nullable Call call = calls.get(block.path("tool_use_id").asString(""));
              if (call != null) {
                call.setResult(block);
              }
            }
          }
        }
        case "error" ->
            streamError =
                JsonLines.firstText(event.path("error").path("message"), event.path("message"));
        case "result" -> result = event;
        default -> {}
      }
    }
    Set<String> denied = new HashSet<>();
    if (result != null) {
      for (JsonNode denial : result.path("permission_denials")) {
        denied.add(denial.path("tool_use_id").asString(""));
      }
    }
    List<ToolCall> toolCalls = new ArrayList<>();
    for (Map.Entry<String, Call> entry : calls.entrySet()) {
      toolCalls.add(entry.getValue().build(denied.contains(entry.getKey())));
    }
    for (Call call : anonymous) {
      toolCalls.add(call.build(false));
    }
    if (result == null) {
      return new NormalizedTranscript(
          assistantMessages, toolCalls, lastText, Usage.UNKNOWN, wallTimeMs, exitCode, streamError);
    }
    return new NormalizedTranscript(
        result.path("num_turns").asInt(assistantMessages),
        toolCalls,
        result.path("result").asString(lastText),
        usage(result),
        wallTimeMs,
        exitCode,
        resultError(result, streamError));
  }

  private static @Nullable String resultError(JsonNode result, @Nullable String streamError) {
    if (!result.path("is_error").asBoolean(false)) {
      return null;
    }
    @Nullable String direct = JsonLines.firstText(result.path("result"));
    if (direct != null) {
      return direct;
    }
    for (JsonNode entry : result.path("errors")) {
      @Nullable String message = JsonLines.firstText(entry, entry.path("message"));
      if (message != null) {
        return message;
      }
    }
    return streamError;
  }

  private static Usage usage(JsonNode result) {
    JsonNode usage = result.path("usage");
    JsonNode inputTokens = usage.path("input_tokens");
    @Nullable Long input = null;
    if (inputTokens.isNumber()) {
      input =
          inputTokens.asLong()
              + count(usage.path("cache_creation_input_tokens"))
              + count(usage.path("cache_read_input_tokens"));
    }
    JsonNode outputTokens = usage.path("output_tokens");
    @Nullable Long output = outputTokens.isNumber() ? outputTokens.asLong() : null;
    JsonNode totalCost = result.path("total_cost_usd");
    @Nullable Double cost = totalCost.isNumber() ? totalCost.asDouble() : null;
    return new Usage(input, output, cost);
  }

  // A field the CLI may leave out or set to null counts as none.
  private static long count(JsonNode node) {
    return node.isNumber() ? node.asLong() : 0;
  }

  // A tool_use block, filled in when its tool_result arrives.
  private static final class Call {
    private final String tool;
    private final JsonNode input;
    private boolean isError;
    private @Nullable Integer exitCode;
    private boolean answered;
    private String output = "";

    Call(JsonNode block) {
      this.tool = block.path("name").asString("");
      this.input = block.path("input");
    }

    void setResult(JsonNode block) {
      answered = true;
      isError = block.path("is_error").asBoolean(false);
      String text = text(block.path("content"));
      output = JsonLines.limit(text);
      Matcher matcher = EXIT_CODE.matcher(text);
      if (matcher.find()) {
        exitCode = Integer.valueOf(matcher.group(1));
      }
    }

    ToolCall build(boolean permissionDenied) {
      @Nullable Integer code = exitCode;
      boolean shell = tool.equals("Bash") || tool.equals("PowerShell");
      if (code == null && shell && answered && !isError) {
        code = 0;
      }
      return new ToolCall(
          tool, target(), input.toString(), code, isError, permissionDenied, output);
    }

    private @Nullable String target() {
      for (String key : TARGET_KEYS) {
        JsonNode value = input.path(key);
        if (value.isString()) {
          return value.asString();
        }
      }
      return null;
    }
  }

  // A tool result's content is a string, or a list of blocks that carry text.
  private static String text(JsonNode content) {
    if (content.isString()) {
      return content.asString();
    }
    StringBuilder text = new StringBuilder();
    for (JsonNode block : content) {
      text.append(block.path("text").asString(""));
    }
    return text.toString();
  }
}
