package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The findings file's schema, which agents and CI steps rely on. */
class FindingsSchemaTest {
  @Test
  void aFindingHasExactlyTheSchemaVersion1Keys() {
    var finding = new FileFinding("javac", null, "error", "A.java", 1, "missing", ":compileJava");

    // Removing or renaming a key, or changing a value's type, must raise the schema version.
    assertThat(FindingsTask.SCHEMA_VERSION).isEqualTo(1);
    assertThat(finding.toJson().keySet())
        .containsExactly("tool", "rule", "severity", "file", "line", "message", "task");
  }
}
