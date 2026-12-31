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
        "int z;\n@Column /*/ one; {\n*/\nString a;\nint b;",
        "int z;\nString a = \"\"\"\n  a; {\n  \"\"\";\nint b;",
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
  void aCommentAtTheStartOfALineIsNoPartOfTheNextDeclaration() {
    assertThat(around("int z;\n// One; {\n@Id\nString a;\nint b;", 4))
        .isEqualTo(new DeclarationLines(3, 4));
  }

  // Each is on lines 1 to 5, and its value has braces.
  @ParameterizedTest
  @ValueSource(
      strings = {
        "F a = on\n  ? i -> {\n    return i;\n  }\n  : null;\nint b;",
        "this.a =\n switch (c) {\n  case 1 -> \"n\";\n  default -> null;\n };\nint b;",
        "return switch (c) {\n  case 1 -> { yield 1; }\n  case 2 -> 2;\n  default -> null;\n};\nb();",
        "F a = new F() {\n  int c = 1;\n  void d() {}\n}\n.e();\nint b;",
        "int[] a = {\n1,\n2\n}\n;\nint b;",
      })
  void aValuesBracesDontEndIt(String source) {
    assertThat(around(source, 1)).isEqualTo(new DeclarationLines(1, 5));
    assertThat(around(source, 6)).isEqualTo(new DeclarationLines(6, 6));
  }

  @Test
  void aLineInsideAValuesBracesIsInItsOwnStatement() {
    String source =
        "F a = () -> {\n  int b =\n      1;\n\n  return b;\n};\nboolean c = a == b;\nvoid d() {\n}\n";

    assertThat(around(source, 2)).isEqualTo(new DeclarationLines(2, 3));
    assertThat(around(source, 5)).isEqualTo(new DeclarationLines(5, 5));
    assertThat(around(source, 1)).isEqualTo(new DeclarationLines(1, 6));
    assertThat(around(source, 6)).isEqualTo(new DeclarationLines(1, 6));
    assertThat(around(source, 8)).isEqualTo(new DeclarationLines(8, 8));
  }

  @Test
  void aNameThatStartsWithReturnIsNoReturn() {
    assertThat(around("returns(a) {\n  b();\n}\nint c;", 1)).isEqualTo(new DeclarationLines(1, 1));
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
        "return",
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
