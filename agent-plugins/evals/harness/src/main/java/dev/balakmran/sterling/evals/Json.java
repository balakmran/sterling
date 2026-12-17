package dev.balakmran.sterling.evals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes the JSON files of a run, in one style. */
public final class Json {
  private static final JsonMapper MAPPER =
      JsonMapper.builder()
          .enable(SerializationFeature.INDENT_OUTPUT)
          .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .build();

  private Json() {}

  /**
   * Writes a value as indented JSON.
   *
   * @param file where to write it
   * @param value the value; a record, a map or a list
   * @throws IOException if the file can't be written
   */
  public static void write(Path file, Object value) throws IOException {
    Files.writeString(file, MAPPER.writeValueAsString(value) + "\n", StandardCharsets.UTF_8);
  }

  /**
   * Reads a value from a JSON file. A key the type doesn't know is ignored.
   *
   * @param file the file
   * @param type the type to read
   * @param <T> the type to read
   * @return the value
   * @throws IOException if the file can't be read
   */
  public static <T> T read(Path file, Class<T> type) throws IOException {
    return MAPPER.readValue(Files.readString(file, StandardCharsets.UTF_8), type);
  }

  /**
   * Parses JSON text into a tree.
   *
   * @param json the text
   * @return the tree
   * @throws IOException if the text isn't JSON
   */
  public static JsonNode tree(String json) throws IOException {
    try {
      return MAPPER.readTree(json);
    } catch (JacksonException e) {
      throw new IOException("Not JSON: " + e.getOriginalMessage(), e);
    }
  }
}
