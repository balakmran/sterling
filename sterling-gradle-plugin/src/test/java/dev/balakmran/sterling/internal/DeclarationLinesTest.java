package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which lines a declaration covers, whatever is written in it and whichever line names it. */
class DeclarationLinesTest {
  private static DeclarationLines around(String source, int line) {
    return DeclarationLines.around(
        SourceLines.of("A.java", source.getBytes(StandardCharsets.UTF_8)), line);
  }

  @ParameterizedTest
  @CsvSource({
    // The class, two fields, a method, its two statements, and a blank line.
    "1, 1, 2",
    "2, 1, 2",
    "3, 3, 3",
    "5, 5, 7",
    "6, 5, 7",
    "7, 5, 7",
    "8, 8, 8",
    "9, 9, 12",
    "11, 9, 12",
    "13, 13, 14",
    "14, 13, 14",
    "15, 15, 15",
    "16, 16, 16",
    "17, 17, 17",
    "19, 19, 20"
  })
  void aLineIsInTheDeclarationOrStatementAroundIt(int line, int first, int last) {
    String source =
        """
        @Entity
        class A {
          /** Not part of it; { */
          // Nor is this.
          @Column
          private
          String a;
          String b;
          @Nullable
          String m(
              @Nullable String x,
              String y) {
            this.a =
                x;
            this.b = y;
          }

          // The last one.
          @Override
          public String toString() {
            return a;
          }
        }
        """;

    assertThat(around(source, line)).isEqualTo(new DeclarationLines(first, last));
  }

  // Each is on lines 2 to 4, and has a semicolon or a bracket that doesn't count.
  @ParameterizedTest
  @ValueSource(
      strings = {
        "int z;\n@Column // one; {\n@Id\nString a;\nint b;",
        "int z;\n@Column /* one;\n( */\nString a;\nint b;",
        "int z; // one\n@Column(name = \"a;(\\\";\")\n@Id\nString a;\nint b;",
        "int z; /* one */\n@Sep(';') @Sep('\\'') @Sep('(')\n@Id\nString a;\nint b;",
        "int z;\n@Doc(\"\"\"\n  a; \" \\\"\"\" ( \"\"\")\nString a;\nint b;",
        "int z;\n@Join({@On(\"a\"),\n@On(\"b\")})\nString a;\nint b;",
        "void z() {}\n@Column\n@Id\nString a;\nint b;",
        "z(() -> { y(); });\nz(() -> {},\nx,\ny);\nint b;",
        "int z;\r\n@Column\r\n@Id\r\nString a;\r\nint b;",
        "int z;\r@Column\r@Id\rString a;\rint b;",
      })
  void whatIsInsideCommentsLiteralsAndParenthesesDoesntEndIt(String source) {
    for (int line = 2; line <= 4; line++) {
      assertThat(around(source, line)).isEqualTo(new DeclarationLines(2, 4));
    }
  }

  @Test
  void declarationsThatShareTheLineAllCount() {
    assertThat(around("int n = 1; @Deprecated\nString a;\nint b;", 1))
        .isEqualTo(new DeclarationLines(1, 2));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "@Column\nString a",
        "@Column(\n\"a",
        "@Column /*\nString a;",
        "}\n)]};",
        "\"\\",
        "",
      })
  void whereNoDeclarationEndsOnlyTheLineCounts(String source) {
    assertThat(around(source, 1)).isEqualTo(new DeclarationLines(1, 1));
  }

  @Test
  void aLinePastTheEndIsItsOwn() {
    assertThat(around("int a;\n", 9)).isEqualTo(new DeclarationLines(9, 9));
  }
}
