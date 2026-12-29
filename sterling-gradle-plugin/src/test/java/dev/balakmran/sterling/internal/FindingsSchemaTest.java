package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.JsonSchemas;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The findings file's schema, which agents and CI steps rely on. */
class FindingsSchemaTest {
  private static final String SCHEMA = "findings.v1.schema.json";

  @Test
  void aFindingHasTheSchemaVersion1KeysInTheSchemasOrder() {
    var finding = new FileFinding("javac", null, "error", "A.java", 1, "missing", ":compileJava");
    List<String> keys = new ArrayList<>(finding.toJson().keySet());
    // FindingsTask adds them after the others.
    keys.addAll(List.of("stale", "newCode", "helpUri"));

    // Removing or renaming a key, or changing a value's type, must raise the schema version.
    assertThat(FindingsTask.SCHEMA_VERSION).isEqualTo(1);
    assertThat(JsonSchemas.declaredKeys(SCHEMA))
        .containsExactly(
            "schemaVersion", "sterling", "project", "profile", "notCompiled", "findings");
    assertThat(keys)
        .containsExactly(
            "tool",
            "rule",
            "severity",
            "file",
            "line",
            "message",
            "task",
            "stale",
            "newCode",
            "helpUri");
    JsonSchemas.assertValid(
        SCHEMA,
        "{\"schemaVersion\":1,\"sterling\":\"1.0.0\",\"project\":\":\",\"profile\":\"STANDARD\","
            + "\"notCompiled\":[],\"findings\":["
            + Json.write(finding.toJson())
                .replace("}", ",\"stale\":false,\"newCode\":true,\"helpUri\":null}")
            + "]}");
  }
}
