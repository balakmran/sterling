package dev.balakmran.sterling.evals.transcript;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the parsers of an agent's JSON lines share. */
final class JsonLines {
  // Enough for a refusal's wording; a build's whole log would bloat normalized.json.
  static final int OUTPUT_LIMIT = ToolCall.OUTPUT_LIMIT;

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private JsonLines() {}

  /**
   * Reads one line.
   *
   * @param line a line of the agent's output
   * @return the JSON object on it, or null for a blank line, text that isn't JSON, or JSON that
   *     isn't an object
   */
  static @Nullable JsonNode object(String line) {
    if (line.isBlank()) {
      return null;
    }
    try {
      JsonNode node = MAPPER.readTree(line);
      return node.isObject() ? node : null;
    } catch (JacksonException e) {
      return null;
    }
  }

  /**
   * Cuts a tool's answer to what a grader may need.
   *
   * @param text the answer
   * @return its first {@value #OUTPUT_LIMIT} characters
   */
  static String limit(String text) {
    return text.length() > OUTPUT_LIMIT ? text.substring(0, OUTPUT_LIMIT) : text;
  }

  /**
   * Returns the first non-blank JSON string among {@code candidates}, or null when none holds one.
   *
   * @param candidates the JSON nodes to check in order
   * @return the first non-blank string value, or null
   */
  static @Nullable String firstText(JsonNode... candidates) {
    for (JsonNode candidate : candidates) {
      if (candidate.isString()) {
        String text = candidate.asString("");
        if (!text.isBlank()) {
          return text;
        }
      }
    }
    return null;
  }
}
