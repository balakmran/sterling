package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.dialect.Dialects;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON Schemas in {@code docs/schemas/}: each is a valid Draft 2020-12 schema, the docs'
 * samples meet theirs, and none breaks what its version promised.
 */
class SchemasTest {
  private static final String BASE = "https://balakmran.github.io/sterling/schemas/";

  // The schemas as version 1 froze them. Within a version a schema may only add: a reader written
  // against these must still read every later document.
  private static final String FROZEN = "schemas/frozen/";

  static List<String> names() {
    return JsonSchemas.names();
  }

  @Test
  void everyContractHasASchemaAndAFrozenCopy() {
    for (String name : names()) {
      assertThat(SchemasTest.class.getResource(FROZEN + name)).describedAs(name).isNotNull();
    }
    assertThat(names())
        .containsExactly(
            "coverage.v1.schema.json",
            "cves.v1.schema.json",
            "detect.v1.schema.json",
            "findings.v1.schema.json",
            "outcomes.v1.schema.json",
            "stl-info.v1.schema.json");
  }

  @ParameterizedTest
  @MethodSource("names")
  void eachSchemaIsAValidDraft202012SchemaWithItsPublishedId(String name) throws IOException {
    String text = Files.readString(JsonSchemas.DIRECTORY.resolve(name));
    Schema meta =
        SchemaRegistry.withDialect(Dialects.getDraft202012())
            .getSchema(SchemaLocation.of("https://json-schema.org/draft/2020-12/schema"));

    assertThat(meta.validate(text, InputFormat.JSON)).isEmpty();
    JsonNode schema = JsonSchemas.node(name);
    assertThat(schema.get("$schema").asString())
        .isEqualTo("https://json-schema.org/draft/2020-12/schema");
    assertThat(schema.get("$id").asString()).isEqualTo(BASE + name);
  }

  @Test
  void theStlInfoSampleInTheDocsMeetsItsSchema() {
    String sample = jsonBlock(guide("configuration.md"), "## Reading the configuration as JSON");

    JsonSchemas.assertValid("stl-info.v1.schema.json", sample);
  }

  @Test
  void theFindingsFileSampleInTheDocsMeetsItsSchema() {
    String sample = jsonBlock(guide("tools.md"), "## The findings file");

    JsonSchemas.assertValid("findings.v1.schema.json", sample);
  }

  @Test
  void aSchemaChecksValuesNotOnlyKeys() {
    assertThat(JsonSchemas.errors("findings.v1.schema.json", finding("\"line\":0"))).isNotEmpty();
    assertThat(JsonSchemas.errors("findings.v1.schema.json", finding("\"severity\":\"info\"")))
        .isNotEmpty();
    assertThat(JsonSchemas.errors("findings.v1.schema.json", finding("\"line\":null"))).isEmpty();
  }

  @ParameterizedTest
  @MethodSource("names")
  void noSchemaBreaksWhatItsFrozenVersionPromised(String name) {
    JsonNode frozen = frozen(name);

    assertThat(breaks(frozen, JsonSchemas.node(name))).isEmpty();
  }

  @Test
  void theBreakingChangeCheckFindsARemovedKeyANarrowedTypeARemovedValueAndAKeyNoLongerRequired() {
    JsonNode frozen = frozen("findings.v1.schema.json");
    ObjectNode changed = (ObjectNode) frozen.deepCopy();
    ObjectNode finding = (ObjectNode) changed.get("$defs").get("finding");
    ObjectNode properties = (ObjectNode) finding.get("properties");
    properties.remove("stale");
    ((ObjectNode) properties.get("line")).put("type", "integer");
    ((ArrayNode) properties.get("severity").get("enum")).remove(1);
    ((ArrayNode) finding.get("required")).remove(0);

    assertThat(breaks(frozen, changed))
        .containsExactlyInAnyOrder(
            "findings[].stale was removed",
            "findings[].line admits [integer, null], now [integer]",
            "findings[].severity no longer allows \"warning\"",
            "findings[] no longer requires tool");
  }

  @Test
  void theBreakingChangeCheckLooksInsideEveryBranch() {
    JsonNode frozen = frozen("cves.v1.schema.json");
    ObjectNode changed = (ObjectNode) frozen.deepCopy();
    String finding = "/$defs/finding/properties";
    ObjectNode least = (ObjectNode) changed.at(finding + "/leastVulnerable/oneOf/1");
    ((ObjectNode) least.get("properties")).remove("advisories");
    ((ArrayNode) least.get("required")).remove(1);
    ((ArrayNode) changed.at(finding + "/lowestClean/oneOf")).remove(1);
    ObjectNode detect = (ObjectNode) frozen("detect.v1.schema.json").deepCopy();
    ((ObjectNode) detect.at("/allOf/0/then")).remove("required");

    assertThat(breaks(frozen, changed))
        .containsExactlyInAnyOrder(
            "findings[].leastVulnerable.advisories was removed",
            "findings[].leastVulnerable no longer requires advisories",
            "findings[].lowestClean admits [null, string], now [string]",
            "findings[].lowestClean's oneOf[1] was removed");
    assertThat(breaks(frozen("detect.v1.schema.json"), detect))
        .containsExactly("the document no longer requires projects");
  }

  @Test
  void addingAKeyOrAValueIsntABreakingChange() {
    JsonNode frozen = frozen("outcomes.v1.schema.json");
    ObjectNode changed = (ObjectNode) frozen.deepCopy();
    ((ObjectNode) changed.get("properties")).putObject("durationMs").put("type", "integer");
    ((ArrayNode) changed.at("/properties/tasks/items/properties/outcome/enum")).add("SKIPPED_NEW");

    assertThat(breaks(frozen, changed)).isEmpty();
  }

  // A document of one finding, with one of its values replaced.
  private static String finding(String replacement) {
    String finding =
        "\"tool\":\"javac\",\"rule\":null,\"severity\":\"error\",\"file\":\"A.java\","
            + "\"line\":1,\"message\":\"m\",\"task\":\":compileJava\",\"stale\":false,"
            + "\"newCode\":null,\"helpUri\":null";
    String key = replacement.substring(0, replacement.indexOf(':') + 1);
    String replaced = finding.replaceFirst(Pattern.quote(key) + "[^,]*", replacement);
    return "{\"schemaVersion\":1,\"sterling\":\"1.0.0\",\"project\":\":\",\"profile\":\"STANDARD\","
        + "\"notCompiled\":[],\"findings\":[{"
        + replaced
        + "}]}";
  }

  private static JsonNode frozen(String name) {
    try (InputStream in = SchemasTest.class.getResourceAsStream(FROZEN + name)) {
      assertThat(in).describedAs(FROZEN + name).isNotNull();
      return JsonSchemas.MAPPER.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * How a schema breaks a reader written against its frozen version: a key removed or renamed, a
   * value's types changed, a value no longer allowed, or a required key made optional.
   */
  static List<String> breaks(JsonNode frozen, JsonNode current) {
    List<String> found = new ArrayList<>();
    compare(frozen, frozen, current, current, "", found);
    return found;
  }

  private static void compare(
      JsonNode frozenRoot,
      JsonNode frozenNode,
      JsonNode currentRoot,
      JsonNode currentNode,
      String path,
      List<String> found) {
    JsonNode was = JsonSchemas.resolve(frozenRoot, frozenNode);
    JsonNode is = JsonSchemas.resolve(currentRoot, currentNode);
    String where = path.isEmpty() ? "the document" : path;

    Set<String> wasTypes = types(frozenRoot, was);
    Set<String> isTypes = types(currentRoot, is);
    if (!wasTypes.equals(isTypes)) {
      found.add(where + " admits " + wasTypes + ", now " + isTypes);
    }
    Set<String> isValues = values(currentRoot, is);
    if (isValues != null) {
      Set<String> wasValues = values(frozenRoot, was);
      for (String value : wasValues == null ? Set.<String>of() : wasValues) {
        if (!isValues.contains(value)) {
          found.add(where + " no longer allows " + value);
        }
      }
    }
    Set<String> isRequired = strings(is.get("required"));
    for (String key : strings(was.get("required"))) {
      if (!isRequired.contains(key)) {
        found.add(where + " no longer requires " + key);
      }
    }

    JsonNode wasProperties = was.get("properties");
    JsonNode isProperties = is.get("properties");
    if (wasProperties != null) {
      for (Map.Entry<String, JsonNode> entry : wasProperties.properties()) {
        String key = path.isEmpty() ? entry.getKey() : path + "." + entry.getKey();
        JsonNode now = isProperties == null ? null : isProperties.get(entry.getKey());
        if (now == null) {
          found.add(key + " was removed");
        } else {
          compare(frozenRoot, entry.getValue(), currentRoot, now, key, found);
        }
      }
    }
    // A branch's keys break readers as the schema's own do; branches pair up by position.
    for (String keyword : List.of("oneOf", "anyOf", "allOf")) {
      JsonNode wasBranches = was.get(keyword);
      JsonNode isBranches = is.get(keyword);
      if (wasBranches == null) {
        continue;
      }
      for (int i = 0; i < wasBranches.size(); i++) {
        if (isBranches == null || i >= isBranches.size()) {
          found.add(where + "'s " + keyword + "[" + i + "] was removed");
        } else {
          compare(frozenRoot, wasBranches.get(i), currentRoot, isBranches.get(i), path, found);
        }
      }
    }
    for (String keyword : List.of("if", "then", "else")) {
      JsonNode wasChild = was.get(keyword);
      JsonNode isChild = is.get(keyword);
      if (wasChild != null && wasChild.isObject()) {
        if (isChild == null || !isChild.isObject()) {
          found.add(where + "'s " + keyword + " was removed");
        } else {
          compare(frozenRoot, wasChild, currentRoot, isChild, path, found);
        }
      }
    }
    for (String keyword : List.of("items", "additionalProperties")) {
      JsonNode wasChild = was.get(keyword);
      JsonNode isChild = is.get(keyword);
      if (wasChild != null && wasChild.isObject()) {
        if (isChild == null || !isChild.isObject()) {
          found.add(where + "'s " + keyword + " was removed");
        } else {
          String child = keyword.equals("items") ? path + "[]" : path + ".*";
          compare(frozenRoot, wasChild, currentRoot, isChild, child, found);
        }
      }
    }
  }

  // The JSON types a schema admits, from type, const, enum, oneOf and anyOf; "any" without them.
  private static Set<String> types(JsonNode root, JsonNode schema) {
    JsonNode node = JsonSchemas.resolve(root, schema);
    Set<String> types = new TreeSet<>();
    JsonNode type = node.get("type");
    if (type != null) {
      if (type.isArray()) {
        type.forEach(t -> types.add(t.asString()));
      } else {
        types.add(type.asString());
      }
      return types;
    }
    if (node.has("const")) {
      types.add(typeOf(node.get("const")));
      return types;
    }
    if (node.has("enum")) {
      node.get("enum").forEach(value -> types.add(typeOf(value)));
      return types;
    }
    for (String keyword : List.of("oneOf", "anyOf")) {
      if (node.has(keyword)) {
        node.get(keyword).forEach(branch -> types.addAll(types(root, branch)));
        return types;
      }
    }
    types.add("any");
    return types;
  }

  private static String typeOf(JsonNode value) {
    if (value.isNull()) {
      return "null";
    } else if (value.isBoolean()) {
      return "boolean";
    } else if (value.isIntegralNumber()) {
      return "integer";
    } else if (value.isNumber()) {
      return "number";
    } else if (value.isString()) {
      return "string";
    } else if (value.isArray()) {
      return "array";
    }
    return "object";
  }

  // The values an enum or const allows, as JSON text; null when any value of its types is allowed.
  private static @Nullable Set<String> values(JsonNode root, JsonNode schema) {
    JsonNode node = JsonSchemas.resolve(root, schema);
    Set<String> values = new LinkedHashSet<>();
    if (node.has("const")) {
      values.add(node.get("const").toString());
      return values;
    }
    if (node.has("enum")) {
      node.get("enum").forEach(value -> values.add(value.toString()));
      return values;
    }
    return null;
  }

  private static Set<String> strings(@Nullable JsonNode array) {
    Set<String> strings = new TreeSet<>();
    if (array != null) {
      array.forEach(value -> strings.add(value.asString()));
    }
    return strings;
  }

  // The first ```json block after a heading.
  private static String jsonBlock(String page, String heading) {
    int start = page.indexOf("\n" + heading + "\n");
    assertThat(start).describedAs(heading).isNotNegative();
    Matcher block = Pattern.compile("```json\\n(.*?)\\n```", Pattern.DOTALL).matcher(page);
    assertThat(block.find(start)).describedAs("a JSON sample under " + heading).isTrue();
    return block.group(1);
  }

  private static String guide(String name) {
    try {
      return Files.readString(Path.of(System.getProperty("sterling.guide"), name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
