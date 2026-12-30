package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Where a field's declaration ends, whatever is written in it. */
class FieldLinesTest {
  private static int last(String source, int first) {
    return FieldLines.last(
        SourceLines.of("A.java", source.getBytes(StandardCharsets.UTF_8)), first);
  }

  @Test
  void aDeclarationEndsAtItsSemicolonNotAtTheNextFields() {
    String source = "class A {\n  @Column\n  private\n  String a;\n  String b;\n}\n";

    assertThat(last(source, 2)).isEqualTo(4);
    assertThat(last(source, 5)).isEqualTo(5);
  }

  // Each ends on line 3, and has a semicolon or a bracket that doesn't count before it.
  @ParameterizedTest
  @ValueSource(
      strings = {
        "@Column // one; {\n@Id\nString a;\nint b;",
        "@Column /* one;\n( */\nString a;\nint b;",
        "@Column(name = \"a;(\\\";\")\n@Id\nString a;\nint b;",
        "@Sep(';') @Sep('\\'') @Sep('(')\n@Id\nString a;\nint b;",
        "@Doc(\"\"\"\n  a; \" \\\"\"\" ( \"\"\")\nString a;\nint b;",
        "Runnable a = () -> {\n  run();\n};\nint b;",
        "int[] a = {\n  1\n};\nint b;",
        "@Column\r\n@Id\r\nString a;\r\nint b;",
        "@Column\r@Id\rString a;\rint b;",
      })
  void whatIsInsideCommentsLiteralsAndBracketsDoesntEndIt(String source) {
    assertThat(last(source, 1)).isEqualTo(3);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "@Column\nString a",
        "@Column(\n\"a",
        "@Column /*\nString a;",
        "a)\n;",
        "\"\\",
        "",
      })
  void whereNoDeclarationEndsOnlyTheFirstLineCounts(String source) {
    assertThat(last(source, 1)).isEqualTo(1);
  }

  @Test
  void aLinePastTheEndIsItsOwn() {
    assertThat(last("int a;\n", 9)).isEqualTo(9);
  }
}
