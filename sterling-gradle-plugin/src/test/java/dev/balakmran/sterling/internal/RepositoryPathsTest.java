package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class RepositoryPathsTest {
  @TempDir Path dir;
  private Path tree;
  private Path module;

  @BeforeEach
  void aModuleInAWorkTree() throws IOException {
    tree = Files.createDirectories(dir.resolve("repo"));
    module = Files.createDirectories(tree.resolve("core"));
    write(module.resolve("src/main/java/app/App.java"));
  }

  private static Path write(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    return Files.writeString(file, "class A {}");
  }

  @Test
  void aPackagePathIsLookedUpInTheSourceDirectories() {
    var paths =
        RepositoryPaths.ofSources(
            tree.toFile(), List.of(new File("missing"), module.resolve("src/main/java").toFile()));

    assertThat(paths.apply("app/App.java")).isEqualTo("core/src/main/java/app/App.java");
    assertThat(paths.apply("app/Other.java")).isNull();
  }

  @Test
  void aModulePathIsPlacedInTheWorkTree() throws IOException {
    Path outside = write(dir.resolve("shared/Outside.java"));
    Path sibling = write(tree.resolve("shared/Shared.java"));
    var paths = RepositoryPaths.ofProject(tree.toFile(), module.toFile());

    assertThat(paths.apply("src/main/java/app/App.java"))
        .isEqualTo("core/src/main/java/app/App.java");
    assertThat(paths.apply(sibling.toString())).isEqualTo("shared/Shared.java");
    assertThat(paths.apply(outside.toString())).isNull();
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aModuleReachedThroughASymbolicLinkIsStillInTheWorkTree() throws IOException {
    Path link = Files.createSymbolicLink(dir.resolve("link"), tree);

    var paths = RepositoryPaths.ofProject(tree.toFile(), link.resolve("core").toFile());

    assertThat(paths.apply("src/main/java/app/App.java"))
        .isEqualTo("core/src/main/java/app/App.java");
  }
}
