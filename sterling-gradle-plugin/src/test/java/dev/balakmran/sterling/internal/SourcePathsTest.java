package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourcePathsTest {
  @TempDir Path dir;

  private Path source(String relative) throws IOException {
    Path file = dir.resolve(relative);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, "class Foo {}\n");
  }

  @Test
  void aSourceUnderTheRootIsPrintedRelativeToItAndResolvesBack() throws IOException {
    Path foo = source("repo/app/src/main/java/com/example/Foo.java");
    File root = dir.resolve("repo").toFile();
    Function<String, String> path =
        SourcePaths.resolver(root, List.of(dir.resolve("repo/app/src/main/java").toFile()));

    String shown = path.apply("com/example/Foo.java");

    assertThat(shown).isEqualTo("app/src/main/java/com/example/Foo.java");
    assertThat(SourcePaths.file(root, shown)).isEqualTo(foo.toFile());
  }

  @Test
  void aRootGivenWithDotSegmentsStillContainsItsSources() throws IOException {
    source("repo/app/src/main/java/com/example/Foo.java");
    File root = dir.resolve("repo/app/..").toFile();
    Function<String, String> path =
        SourcePaths.resolver(root, List.of(dir.resolve("repo/app/./src/main/java").toFile()));

    assertThat(path.apply("com/example/Foo.java"))
        .isEqualTo("app/src/main/java/com/example/Foo.java");
  }

  @Test
  void aSourceOutsideTheRootIsPrintedAbsoluteAndResolvesToItself() throws IOException {
    Path foo = source("shared/src/main/java/com/example/Foo.java");
    File root = dir.resolve("repo").toFile();
    Function<String, String> path =
        SourcePaths.resolver(root, List.of(dir.resolve("shared/src/main/java").toFile()));

    String shown = path.apply("com/example/Foo.java");

    assertThat(Path.of(shown)).isAbsolute();
    assertThat(SourcePaths.file(root, shown)).isFile().isEqualTo(foo.toFile());
  }

  @Test
  void aSourceFoundNowhereKeepsItsPackagePath() {
    Function<String, String> path =
        SourcePaths.resolver(dir.toFile(), List.of(dir.resolve("src").toFile()));

    assertThat(path.apply("com/example/Gone.java")).isEqualTo("com/example/Gone.java");
  }
}
