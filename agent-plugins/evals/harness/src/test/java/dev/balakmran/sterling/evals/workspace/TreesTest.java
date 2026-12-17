package dev.balakmran.sterling.evals.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.TestRepos;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TreesTest {
  @TempDir Path temp;

  @Test
  void deletesReadOnlyFilesAndIgnoresAMissingDirectory() throws Exception {
    Path tree = temp.resolve("tree");
    Path pack = tree.resolve(".git/objects/pack/pack-1.pack");
    TestRepos.write(pack, "pack");
    assertThat(pack.toFile().setReadOnly()).isTrue();

    Trees.delete(tree);
    Trees.delete(tree);

    assertThat(tree).doesNotExist();
  }

  @Test
  void deletesAnEmptyDirectory() throws Exception {
    Path empty = Files.createDirectories(temp.resolve("empty"));

    Trees.delete(empty);

    assertThat(empty).doesNotExist();
  }
}
