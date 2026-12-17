package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JsonTest {
  @TempDir Path temp;

  @Test
  @SuppressWarnings("unchecked")
  void writesAndReadsAFile() throws IOException {
    Path file = temp.resolve("a.json");

    Json.write(file, Map.of("a", 1));

    assertThat(Json.read(file, Map.class)).isEqualTo(Map.of("a", 1));
  }

  @Test
  void aCorruptFileIsAnIOExceptionThatNamesIt() throws IOException {
    Path file = temp.resolve("summary.json");
    TestRepos.write(file, "{\"trials\":");

    assertThatThrownBy(() -> Json.read(file, Map.class))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("summary.json");
  }

  @Test
  void aValueJacksonCannotWriteIsAnIOException() {
    assertThatThrownBy(() -> Json.write(temp.resolve("x.json"), new Broken()))
        .isInstanceOf(IOException.class);
  }

  /** A value whose getter fails, as Jackson reports a value it can't write. */
  public static final class Broken {
    /** Fails when read. */
    public int getValue() {
      return Integer.parseInt("broken");
    }
  }
}
