package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.dialect.Dialects;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON Schemas under {@code docs/schemas/}, which stlInfo, the findings file and the agent
 * scripts promise to meet, and checks of a document against one.
 */
public final class JsonSchemas {
  static final Path DIRECTORY = Path.of(System.getProperty("sterling.guide"), "schemas");
  static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String BASE = "https://balakmran.github.io/sterling/schemas/";
  private static final Map<String, Schema> LOADED = new ConcurrentHashMap<>();

  private JsonSchemas() {}

  /** Every schema file's name, such as {@code stl-info.v1.schema.json}, sorted. */
  static List<String> names() {
    try (Stream<Path> files = Files.list(DIRECTORY)) {
      return files
          .map(file -> file.getFileName().toString())
          .filter(name -> name.endsWith(".schema.json"))
          .sorted()
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static JsonNode read(Path file) {
    try {
      return MAPPER.readTree(Files.readString(file));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** A schema file, parsed. */
  static JsonNode node(String name) {
    return read(DIRECTORY.resolve(name));
  }

  /** What's wrong with a document by a schema; empty when it's valid. */
  static List<String> errors(String name, String json) {
    Schema schema = LOADED.computeIfAbsent(name, JsonSchemas::load);
    return schema.validate(json, InputFormat.JSON).stream().map(Object::toString).toList();
  }

  private static Schema load(String name) {
    Map<String, String> all = new LinkedHashMap<>();
    for (String file : names()) {
      try {
        all.put(BASE + file, Files.readString(DIRECTORY.resolve(file)));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    SchemaRegistry registry =
        SchemaRegistry.withDialect(Dialects.getDraft202012(), builder -> builder.schemas(all));
    return registry.getSchema(SchemaLocation.of(BASE + name));
  }

  /**
   * Asserts that a document meets a schema and names no key the schema doesn't declare: a reader
   * must ignore an unknown key, so the schema is the only place a new one can be documented.
   */
  public static void assertValid(String name, String json) {
    assertThat(errors(name, json)).describedAs("%s against %s", json, name).isEmpty();
    List<String> undeclared = new ArrayList<>();
    JsonNode schema = node(name);
    undeclared(schema, schema, MAPPER.readTree(json), "", undeclared);
    assertThat(undeclared).describedAs("keys %s doesn't declare", name).isEmpty();
  }

  // Walks the document beside the schema, following $ref, properties, items and maps' values.
  private static void undeclared(
      JsonNode root, JsonNode schema, JsonNode value, String path, List<String> found) {
    JsonNode resolved = resolve(root, schema);
    if (value.isArray()) {
      JsonNode items = resolved.get("items");
      if (items != null) {
        for (JsonNode item : value) {
          undeclared(root, items, item, path + "[]", found);
        }
      }
      return;
    }
    if (!value.isObject()) {
      return;
    }
    Map<String, JsonNode> properties = new LinkedHashMap<>();
    collectProperties(root, resolved, properties);
    JsonNode additional = resolved.get("additionalProperties");
    for (Map.Entry<String, JsonNode> entry : value.properties()) {
      String key = path.isEmpty() ? entry.getKey() : path + "." + entry.getKey();
      JsonNode declared = properties.get(entry.getKey());
      if (declared != null) {
        undeclared(root, declared, entry.getValue(), key, found);
      } else if (additional != null && additional.isObject()) {
        undeclared(root, additional, entry.getValue(), key, found);
      } else {
        found.add(key);
      }
    }
  }

  // A schema's properties, with those of the branches of a oneOf, anyOf or allOf.
  private static void collectProperties(
      JsonNode root, JsonNode schema, Map<String, JsonNode> properties) {
    JsonNode own = schema.get("properties");
    if (own != null) {
      for (Map.Entry<String, JsonNode> entry : own.properties()) {
        properties.putIfAbsent(entry.getKey(), entry.getValue());
      }
    }
    for (String keyword : List.of("oneOf", "anyOf", "allOf")) {
      JsonNode branches = schema.get(keyword);
      if (branches != null) {
        for (JsonNode branch : branches) {
          collectProperties(root, resolve(root, branch), properties);
        }
      }
    }
  }

  /** A schema with a local {@code $ref} followed, or the schema itself. */
  static JsonNode resolve(JsonNode root, JsonNode schema) {
    JsonNode ref = schema.get("$ref");
    if (ref == null) {
      return schema;
    }
    // A local reference is a JSON Pointer after the "#".
    return resolve(root, root.at(ref.asString().substring(1)));
  }

  /**
   * The dotted paths of every key a schema declares, in its order: {@code
   * format.versions.spotless}. An object reached through {@code additionalProperties}, a map, adds
   * no paths of its own.
   */
  public static List<String> declaredKeys(String name) {
    JsonNode schema = node(name);
    List<String> keys = new ArrayList<>();
    declaredKeys(schema, schema, "", keys);
    return keys;
  }

  private static void declaredKeys(
      JsonNode root, JsonNode schema, String prefix, List<String> keys) {
    @Nullable JsonNode properties = resolve(root, schema).get("properties");
    if (properties == null) {
      return;
    }
    for (Map.Entry<String, JsonNode> entry : properties.properties()) {
      keys.add(prefix + entry.getKey());
      declaredKeys(root, entry.getValue(), prefix + entry.getKey() + ".", keys);
    }
  }
}
