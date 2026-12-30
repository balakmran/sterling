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
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.jgit.api.Git;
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
  private static final Pattern LINE_ENDING = Pattern.compile("\\r+\\n|\\r|\\n");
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
    if (mayBeUtf16(before) || mayBeUtf16(after)) {
      return;
    }
    commit(before);
    Files.write(dir.resolve("A.java"), after);

    var result =
        ChangedLines.since(
            dir.toFile(), "main", "sterling.newCodeFrom", ChangedLines.JAVA, List.of(dir.toFile()));

    SortedMap<Integer, String> oldLines = lines(before);
    SortedMap<Integer, String> newLines = lines(after);
    SortedSet<Integer> changed = result.lines().getOrDefault("A.java", new TreeSet<>());
    SortedSet<Integer> beside = result.besideDeletions().getOrDefault("A.java", new TreeSet<>());
    int last = newLines.isEmpty() ? 0 : newLines.lastKey();
    assertThat(newLines.keySet()).containsAll(changed);
    assertThat(beside).allMatch(line -> newLines.containsKey(line) || line > last);
    List<String> unchanged = new ArrayList<>();
    newLines.forEach((line, text) -> {
      if (!changed.contains(line)) {
        unchanged.add(text);
      }
    });
    assertThat(isSubsequence(unchanged, oldLines.values()))
        .as("unchanged lines %s are the old file's %s, in order", unchanged, oldLines)
        .isTrue();
    if (!result.touches("A.java")) {
      assertThat(List.copyOf(newLines.values())).isEqualTo(List.copyOf(oldLines.values()));
    }
  }

  // Compared after decoding, which this test's lines don't model.
  private static boolean mayBeUtf16(byte[] content) {
    return content.length >= 2
        && (content[0] == 0 || content[1] == 0 || (content[0] & content[1] & 0xfe) == 0xfe);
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

  // Lines by javac's number, without trailing blanks. Each extra carriage return before a line feed
  // ends an empty line, which only counts towards the numbers.
  private static SortedMap<Integer, String> lines(byte[] content) {
    SortedMap<Integer, String> lines = new TreeMap<>();
    String text = new String(content, StandardCharsets.ISO_8859_1);
    Matcher ending = LINE_ENDING.matcher(text);
    int number = 1;
    int start = 0;
    while (ending.find()) {
      lines.put(number, stripTrailing(text.substring(start, ending.start())));
      number += Math.max(1, ending.group().length() - 1);
      start = ending.end();
    }
    if (start < text.length()) {
      lines.put(number, stripTrailing(text.substring(start)));
    }
    return lines;
  }

  private static String stripTrailing(String line) {
    return line.replaceFirst("[ \t]+\\z", "");
  }

  private static boolean isSubsequence(List<String> part, Collection<String> whole) {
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
