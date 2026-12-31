package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.diff.ContentSource;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.junit.jupiter.api.Test;

class RememberedContentsTest {
  private final List<String> reads = new ArrayList<>();
  private boolean workingTree;

  // Each file's content is its path.
  private final ContentSource files =
      new ContentSource() {
        @Override
        public long size(String path, ObjectId id) {
          reads.add("size " + path);
          return path.length();
        }

        @Override
        public ObjectLoader open(String path, ObjectId id) {
          reads.add("open " + path);
          return new ObjectLoader.SmallObject(
              Constants.OBJ_BLOB, path.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public boolean isWorkingTreeSource() {
          return workingTree;
        }

        @Override
        public void close() {
          reads.add("close");
        }
      };

  private static String open(ContentSource source, String path) throws Exception {
    return new String(source.open(path, ObjectId.zeroId()).getBytes(), StandardCharsets.UTF_8);
  }

  @Test
  void aFileIsReadOnce() throws Exception {
    var remembered = new RememberedContents(files, 100);

    for (int time = 0; time < 3; time++) {
      assertThat(open(remembered, "A.java")).isEqualTo("A.java");
      assertThat(remembered.size("A.java", ObjectId.zeroId())).isEqualTo(6);
    }

    assertThat(reads).containsExactly("open A.java", "size A.java");
  }

  @Test
  void itIsAWorkingTreeWhenItsSourceIsAndClosesItsSource() {
    var remembered = new RememberedContents(files, 100);

    assertThat(remembered.isWorkingTreeSource()).isFalse();
    workingTree = true;
    assertThat(remembered.isWorkingTreeSource()).isTrue();

    remembered.close();
    assertThat(reads).containsExactly("close");
  }

  @Test
  void aFilePastTheLimitIsReadEachTimeAndOneThatFillsItIsKept() throws Exception {
    var remembered = new RememberedContents(files, 12);

    for (int time = 0; time < 2; time++) {
      assertThat(open(remembered, "A.java")).isEqualTo("A.java");
      assertThat(open(remembered, "Longer.java")).isEqualTo("Longer.java");
      assertThat(open(remembered, "B.java")).isEqualTo("B.java");
      assertThat(open(remembered, "C.java")).isEqualTo("C.java");
    }

    assertThat(reads)
        .containsExactly(
            "open A.java",
            "open Longer.java",
            "open B.java",
            "open C.java",
            "open Longer.java",
            "open C.java");
  }
}
