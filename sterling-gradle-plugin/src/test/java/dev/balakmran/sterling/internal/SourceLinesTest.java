package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * How a source is split, at its edges: nothing but line endings, no final one, a single character.
 */
class SourceLinesTest {
  private static SourceLines of(String source) {
    return SourceLines.of("A.java", source.getBytes(StandardCharsets.UTF_8));
  }

  @ParameterizedTest
  @ValueSource(strings = {"\n\n\n", "\r\r\r", "\r\n\r\n\r\n"})
  void aSourceOfOnlyLineEndingsHasThatManyLines(String source) {
    SourceLines lines = of(source);

    assertThat(lines.text().size()).isEqualTo(3);
    for (int index = 0; index <= 3; index++) {
      assertThat(lines.number(index)).isEqualTo(index + 1);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"a\nb", "a\nb\n", "a\rb", "a\r\nb"})
  void theLineAfterTheLastIsNumberedWithOrWithoutAFinalLineEnding(String source) {
    SourceLines lines = of(source);

    assertThat(lines.text().size()).isEqualTo(2);
    assertThat(lines.number(2)).isEqualTo(3);
  }

  @Test
  void anEmptySourcesNextLineIsTheFirst() {
    assertThat(of("").number(0)).isEqualTo(1);
  }

  @Test
  void aSingleUtf16CharacterIsRead() {
    SourceLines lines = SourceLines.of("A.java", "a".getBytes(StandardCharsets.UTF_16LE));

    assertThat(lines.text().getString(0)).isEqualTo("a");
  }
}
