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
  void copiesEverythingButTheFilesADesktopLeavesInFolders() throws Exception {
    Path from = temp.resolve("from");
    TestRepos.write(from.resolve("build.gradle.kts"), "plugins {}");
    TestRepos.write(from.resolve("src/.DS_Store"), "finder");
    TestRepos.write(from.resolve("src/Thumbs.db"), "explorer");
    TestRepos.write(from.resolve("src/Desktop.ini"), "explorer");
    TestRepos.write(from.resolve("src/ehthumbs.db"), "explorer");
    TestRepos.write(from.resolve("src/._Main.java"), "apple double");
    TestRepos.write(from.resolve("src/Main.java"), "class Main {}");
    Path to = temp.resolve("to");

    Trees.copy(from, to, relative -> false);

    assertThat(to.resolve("build.gradle.kts")).hasContent("plugins {}");
    assertThat(to.resolve("src/Main.java")).hasContent("class Main {}");
    assertThat(to.resolve("src/.DS_Store")).doesNotExist();
    assertThat(to.resolve("src/Thumbs.db")).doesNotExist();
    assertThat(to.resolve("src/Desktop.ini")).doesNotExist();
    assertThat(to.resolve("src/ehthumbs.db")).doesNotExist();
    assertThat(to.resolve("src/._Main.java")).doesNotExist();
  }

  @Test
  void tellsDesktopFilesInAnyCaseFromTheTreesOwn() {
    assertThat(Trees.isDesktopFile(".DS_Store")).isTrue();
    assertThat(Trees.isDesktopFile(".ds_store")).isTrue();
    assertThat(Trees.isDesktopFile("THUMBS.DB")).isTrue();
    assertThat(Trees.isDesktopFile("._build.gradle.kts")).isTrue();
    assertThat(Trees.isDesktopFile(".gitignore")).isFalse();
    assertThat(Trees.isDesktopFile("desktop.ini.txt")).isFalse();
    assertThat(Trees.isDesktopFile("Main.java")).isFalse();
  }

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
