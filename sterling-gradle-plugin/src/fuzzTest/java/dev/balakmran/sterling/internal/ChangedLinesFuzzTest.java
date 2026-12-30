package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.TreeFormatter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares two arbitrary versions of a file. A line that {@link ChangedLines} wrongly leaves out is
 * one the new-code gates never check, so whatever it leaves out must be in the old version.
 *
 * <p>An input is the committed version and the working tree's, with a {@code |} between them.
 */
class ChangedLinesFuzzTest {
  private static final PersonIdent AUTHOR = new PersonIdent("Sterling", "sterling@example.com");

  @TempDir Path dir;
  private Git git;

  @BeforeEach
  void init() throws Exception {
    git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call();
    var config = git.getRepository().getConfig();
    config.setString("core", null, "autocrlf", "false");
    config.save();
  }

  @AfterEach
  void close() {
    git.close();
  }

  @FuzzTest
  void theLinesLeftOutAreTheOldFilesOwn(FuzzedDataProvider data) throws Exception {
    byte[] input = data.consumeRemainingAsBytes();
    int split = 0;
    while (split < input.length && input[split] != '|') {
      split++;
    }
    byte[] before = Arrays.copyOf(input, split);
    byte[] after = Arrays.copyOfRange(input, Math.min(split + 1, input.length), input.length);
    // JGit takes a file with a NUL or a lone carriage return for binary, and finds no lines in it.
    if (isBinary(before) || isBinary(after)) {
      return;
    }
    commit(before);
    Files.write(dir.resolve("A.java"), after);

    var result = ChangedLines.since(dir.toFile(), "main", "sterling.newCodeFrom");

    List<String> oldLines = lines(before);
    List<String> newLines = lines(after);
    SortedSet<Integer> changed = result.lines().getOrDefault("A.java", new TreeSet<>());
    SortedSet<Integer> beside = result.besideDeletions().getOrDefault("A.java", new TreeSet<>());
    assertThat(changed).allMatch(line -> line >= 1 && line <= newLines.size());
    assertThat(beside).allMatch(line -> line >= 1 && line <= newLines.size() + 1);
    List<String> unchanged = new ArrayList<>();
    for (int line = 1; line <= newLines.size(); line++) {
      if (!changed.contains(line)) {
        unchanged.add(newLines.get(line - 1));
      }
    }
    assertThat(isSubsequence(unchanged, oldLines))
        .as("unchanged lines %s are the old file's %s, in order", unchanged, oldLines)
        .isTrue();
    if (!result.touches("A.java")) {
      assertThat(newLines).isEqualTo(oldLines);
    }
  }

  private static boolean isBinary(byte[] content) {
    return RawText.isBinary(content, content.length, true);
  }

  // Written straight to the object database: with no index, every file is read.
  private void commit(byte[] content) throws IOException {
    var repository = git.getRepository();
    try (ObjectInserter inserter = repository.newObjectInserter()) {
      TreeFormatter tree = new TreeFormatter();
      tree.append("A.java", FileMode.REGULAR_FILE, inserter.insert(Constants.OBJ_BLOB, content));
      CommitBuilder commit = new CommitBuilder();
      commit.setTreeId(inserter.insert(tree));
      commit.setAuthor(AUTHOR);
      commit.setCommitter(AUTHOR);
      ObjectId id = inserter.insert(commit);
      inserter.flush();
      RefUpdate main = repository.updateRef("refs/heads/main");
      main.setNewObjectId(id);
      main.forceUpdate();
    }
  }

  // Trailing blanks and the line ending don't make a line differ.
  private static List<String> lines(byte[] content) {
    List<String> lines = new ArrayList<>();
    int start = 0;
    for (int end = 0; end < content.length; end++) {
      if (content[end] == '\n' || end == content.length - 1) {
        String line = new String(content, start, end + 1 - start, StandardCharsets.ISO_8859_1);
        lines.add(line.replaceFirst("[ \t\r\n]+\\z", ""));
        start = end + 1;
      }
    }
    return lines;
  }

  private static boolean isSubsequence(List<String> part, List<String> whole) {
    Iterator<String> rest = whole.iterator();
    for (String line : part) {
      boolean found = false;
      while (!found && rest.hasNext()) {
        found = rest.next().equals(line);
      }
      if (!found) {
        return false;
      }
    }
    return true;
  }
}
