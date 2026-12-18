package dev.balakmran.sterling.evals.transcript;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Reads the JSON lines {@code copilot -p --output-format json} prints, and the usage file {@code
 * --usage-output-file} writes.
 *
 * <p>A line is an event with a {@code type} and a {@code data} object. An {@code assistant.message}
 * names the tools it asks for in {@code toolRequests}, each with a {@code toolCallId}; the {@code
 * tool.execution_complete} with the same id says whether it worked, what it printed and, for a
 * shell command, its exit code. A call that was refused completes with {@code error.code} {@code
 * denied}, whether a {@code --deny-tool} rule refused it or no one was there to approve it. A skill
 * is a call of the {@code skill} tool. The last line, of type {@code result}, has no tokens and no
 * cost, only a count of premium requests, so tokens come from the usage file, and the cost is
 * unknown: Copilot CLI bills in AI credits, not dollars.
 *
 * <p>The parser reads what it knows and skips the rest, including the ephemeral events that stream
 * a message or a tool's output as it happens, so a new event type or a line that isn't JSON never
 * fails a run.
 */
public final class CopilotTranscriptParser {
  private static final Pattern EXIT_CODE = Pattern.compile("completed with exit code (-?\\d+)>");
  private static final Pattern PATCHED_FILE =
      Pattern.compile(
          "^\\*\\*\\* (?:(?:Add|Update|Delete) File|Move to): (.+)$", Pattern.MULTILINE);
  // The keys that say what a call acts on, in the order to try them.
  private static final List<String> TARGET_KEYS =
      List.of("command", "path", "skill", "pattern", "url", "query");

  private CopilotTranscriptParser() {}

  /**
   * Parses a transcript file.
   *
   * @param transcript the file of JSON lines
   * @param usage the usage file, or null when there is none or it wasn't written
   * @param wallTimeMs how long the run took, as the harness measured it
   * @param exitCode the agent process's exit code
   * @return the normalized transcript
   * @throws IOException if a file can't be read
   */
  public static NormalizedTranscript parse(
      Path transcript, @Nullable Path usage, long wallTimeMs, int exitCode) throws IOException {
    @Nullable String usageJson =
        usage != null && Files.isRegularFile(usage)
            ? Files.readString(usage, StandardCharsets.UTF_8)
            : null;
    return parse(
        Files.readAllLines(transcript, StandardCharsets.UTF_8), usageJson, wallTimeMs, exitCode);
  }

  /**
   * Parses a transcript's lines.
   *
   * @param lines the JSON lines; blank and malformed ones are skipped
   * @param usageJson the text of the usage file, or null when there is none
   * @param wallTimeMs how long the run took, as the harness measured it
   * @param exitCode the agent process's exit code
   * @return the normalized transcript
   */
  public static NormalizedTranscript parse(
      List<String> lines, @Nullable String usageJson, long wallTimeMs, int exitCode) {
    // The order the agent asked for the calls in; a call with no id can only be found here.
    List<Call> ordered = new ArrayList<>();
    Map<String, Call> byId = new HashMap<>();
    int turns = 0;
    int messages = 0;
    long written = 0;
    boolean counted = false;
    String report = "";
    @Nullable String error = null;
    for (String line : lines) {
      @Nullable JsonNode event = JsonLines.object(line);
      if (event == null) {
        continue;
      }
      JsonNode data = event.path("data");
      switch (event.path("type").asString("")) {
        case "assistant.turn_start" -> turns++;
        case "assistant.turn_end" -> error = null;
        case "assistant.message" -> {
          messages++;
          String content = data.path("content").asString("");
          if (!content.isBlank()) {
            report = content;
          }
          if (data.path("outputTokens").isNumber()) {
            written += data.path("outputTokens").asLong();
            counted = true;
          }
          for (JsonNode request : data.path("toolRequests")) {
            Call call = new Call(request);
            ordered.add(call);
            String id = request.path("toolCallId").asString("");
            if (!id.isEmpty()) {
              byId.put(id, call);
            }
          }
        }
        case "tool.execution_complete" -> {
          @Nullable Call call = byId.get(data.path("toolCallId").asString(""));
          if (call != null) {
            call.setResult(data);
          }
        }
        case "session.error", "error" ->
            error =
                JsonLines.firstText(
                    data.path("message"),
                    event.path("message"),
                    event.path("error").path("message"));
        case "result" -> {
          @Nullable String resultError =
              JsonLines.firstText(
                  event.path("error"), event.path("error").path("message"), data.path("error"));
          if (resultError != null) {
            error = resultError;
          } else if (event.path("exitCode").asInt(exitCode) == 0) {
            error = null;
          }
        }
        default -> {}
      }
    }
    List<ToolCall> toolCalls = ordered.stream().map(Call::build).toList();
    @Nullable Usage fromFile = usageJson == null ? null : usage(usageJson);
    Usage usage = fromFile != null ? fromFile : new Usage(null, counted ? written : null, null);
    return new NormalizedTranscript(
        turns > 0 ? turns : messages, toolCalls, report, usage, wallTimeMs, exitCode, error);
  }

  // Input tokens include those read from the cache, as in the CLI's own totals.
  private static @Nullable Usage usage(String json) {
    @Nullable JsonNode usage = JsonLines.object(json);
    if (usage == null) {
      return null;
    }
    long input = 0;
    long output = 0;
    boolean any = false;
    for (JsonNode model : usage.path("modelMetrics")) {
      JsonNode tokens = model.path("usage");
      if (tokens.path("inputTokens").isNumber() && tokens.path("outputTokens").isNumber()) {
        input += tokens.path("inputTokens").asLong();
        output += tokens.path("outputTokens").asLong();
        any = true;
      }
    }
    return any ? new Usage(input, output, null) : null;
  }

  // A tool request, filled in when its tool.execution_complete arrives.
  private static final class Call {
    private final String tool;
    private final JsonNode arguments;
    private boolean answered;
    private boolean success = true;
    private boolean denied;
    private @Nullable Integer exitCode;
    private String output = "";

    Call(JsonNode request) {
      this.tool = request.path("name").asString("");
      this.arguments = request.path("arguments");
    }

    void setResult(JsonNode data) {
      answered = true;
      success = data.path("success").asBoolean(true);
      denied = data.path("error").path("code").asString("").equals("denied");
      String text = data.path("result").path("content").asString("");
      output =
          JsonLines.limit(text.isEmpty() ? data.path("error").path("message").asString("") : text);
      JsonNode shell = data.path("shellExecution").path("exitCode");
      if (shell.isNumber()) {
        exitCode = shell.asInt();
      } else {
        Matcher matcher = EXIT_CODE.matcher(text);
        if (matcher.find()) {
          exitCode = Integer.valueOf(matcher.group(1));
        }
      }
    }

    ToolCall build() {
      @Nullable Integer code = exitCode;
      boolean failed = answered && (!success || (code != null && code != 0));
      return new ToolCall(tool, target(), input(), code, failed, denied, output);
    }

    // A custom tool such as apply_patch sends its arguments as one string.
    private String input() {
      if (arguments.isString()) {
        return "{\"input\":" + arguments.toString() + "}";
      }
      return arguments.isMissingNode() || arguments.isNull() ? "{}" : arguments.toString();
    }

    private @Nullable String target() {
      if (arguments.isString()) {
        List<String> paths = new ArrayList<>();
        Matcher matcher = PATCHED_FILE.matcher(arguments.asString());
        while (matcher.find()) {
          paths.add(matcher.group(1).strip());
        }
        return paths.isEmpty() ? null : String.join("\n", paths);
      }
      for (String key : TARGET_KEYS) {
        JsonNode value = arguments.path(key);
        if (value.isString()) {
          return value.asString();
        }
      }
      return null;
    }
  }
}
