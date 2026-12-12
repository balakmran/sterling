package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A file Sterling can't read or write is named, with the reason, in the one message Gradle prints.
 */
class FileErrorsTest {
  @TempDir Path dir;

  @Test
  void aFileThatIsNotUtf8IsNamed() throws IOException {
    // Java's message for it is only "Input length = 1".
    Path file = Files.write(dir.resolve("latin1.txt"), new byte[] {'a', '\t', (byte) 0xFC, '\n'});

    assertNames("Couldn't read " + file, () -> ClassFiles.readMap(file));
    assertNames("Couldn't read " + file, () -> FileFinding.read(file));
    assertNames("Couldn't read " + file, () -> GeneratedClassesTask.read(file.toFile()));
    assertNames("Couldn't read " + file, () -> CoverageTestsTask.read(file.toFile()));
  }

  @Test
  void aFileThatCannotBeWrittenIsNamed() throws IOException {
    Path taken = Files.createDirectory(dir.resolve("taken"));

    assertNames("Couldn't write " + taken, () -> ClassFiles.writeMap(taken, Map.of("a", "b")));
    assertNames("Couldn't write " + taken, () -> FileFinding.write(taken, List.of()));
  }

  private static void assertNames(String message, ThrowingCallable action) {
    assertThatThrownBy(action)
        .isInstanceOf(UncheckedIOException.class)
        .cause()
        .isInstanceOf(IOException.class)
        .satisfies(cause -> assertThatThrownBy(action).hasMessage(message + ": " + cause));
  }
}
