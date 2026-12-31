package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheBuilder;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ChangedLinesTest {
  private static final PersonIdent AUTHOR = new PersonIdent("Sterling", "sterling@example.com");

  private static final String SETTING = "sterling.coverage.newCodeFrom";

  private final FileTime anHourAgo =
      FileTime.from(Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));

  @TempDir Path dir;
  private Git git;

  @BeforeEach
  void init() throws Exception {
    git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call();
    // Pinned, so a Git for Windows system autocrlf can't change the committed blobs.
    var config = git.getRepository().getConfig();
    config.setString("core", null, "autocrlf", "false");
    config.save();
  }

  @AfterEach
  void close() {
    git.close();
  }

  private void write(String path, String content) throws IOException {
    Path file = dir.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content, StandardCharsets.UTF_8);
  }

  private void commit(String message) throws GitAPIException {
    git.add().addFilepattern(".").call();
    git.add().setUpdate(true).addFilepattern(".").call();
    git.commit().setMessage(message).setAuthor(AUTHOR).setCommitter(AUTHOR).setSign(false).call();
  }

  private void branch(String name) throws GitAPIException {
    git.checkout().setCreateBranch(true).setName(name).call();
  }

  private ChangedLines.Result since(String ref) {
    return since(dir.toFile(), ref, SETTING);
  }

  private static ChangedLines.Result since(File directory, String ref, String setting) {
    return ChangedLines.since(directory, ref, setting, ChangedLines.JAVA, List.of(directory));
  }

  private static SortedSet<Integer> lines(Integer... numbers) {
    return new TreeSet<>(List.of(numbers));
  }

  // Four lines on main and a feature branch from it.
  private void fourLinesOnABranch() throws Exception {
    write("A.java", "a\nb\nc\nd\n");
    commit("base");
    branch("feature");
  }

  @Test
  void anInsertedLineCountsAndADeletedOneDoesnt() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nX\nb\nc\n");
    commit("insert one, delete one");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(2)));
  }

  // A repository in shared/, at a commit of its own.
  private Git nested(String path) throws Exception {
    return Git.init().setDirectory(dir.resolve(path).toFile()).setInitialBranch("main").call();
  }

  private static void commit(Git repository) throws GitAPIException {
    repository.add().addFilepattern(".").call();
    repository
        .commit()
        .setMessage("nested")
        .setAuthor(AUTHOR)
        .setCommitter(AUTHOR)
        .setSign(false)
        .call();
  }

  @Test
  void aSubmodulesLinesAreComparedWithTheCommitItWasAt() throws Exception {
    try (Git shared = nested("shared")) {
      write("shared/src/A.java", "a\nb\n");
      write("shared/src/Old.java", "a\n");
      commit(shared);
      write("Own.java", "a\n");
      commit("base");
      branch("feature");

      assertThat(since("main").lines()).isEmpty();

      write("shared/src/A.java", "a\nB\n");
      write("shared/src/New.java", "a\n");
      var uncommitted = Map.of("shared/src/A.java", lines(2), "shared/src/New.java", lines(1));
      assertThat(since("main").lines()).containsExactlyInAnyOrderEntriesOf(uncommitted);

      commit(shared);
      assertThat(since("main").lines()).containsExactlyInAnyOrderEntriesOf(uncommitted);

      commit("bump the submodule");
      assertThat(since("main").lines()).containsExactlyInAnyOrderEntriesOf(uncommitted);

      write("shared/src/A.java", "a\n");
      assertThat(since("main").besideDeletions())
          .containsExactly(Map.entry("shared/src/A.java", lines(1, 2)));
    }
  }

  @Test
  void everyLineOfARepositoryTheMergeBaseDoesntHaveCountsUnlessIgnored() throws Exception {
    write(".gitignore", "ignored/\n");
    commit("base");
    branch("feature");
    try (Git added = nested("added");
        Git deeper = nested("added/deeper");
        Git ignored = nested("ignored")) {
      write("added/deeper/B.java", "a\n");
      commit(deeper);
      write("added/A.java", "a\nb\n");
      commit(added);
      write("ignored/C.java", "a\n");
      commit(ignored);

      assertThat(since("main").lines())
          .containsExactly(
              Map.entry("added/A.java", lines(1, 2)), Map.entry("added/deeper/B.java", lines(1)));
    }
  }

  @Test
  void everyLineOfASubmoduleCountsWhenItsCloneDoesntHaveTheOldCommit() throws Exception {
    try (Git shared = nested("shared")) {
      write("shared/A.java", "a\nb\n");
      commit(shared);
      commit("base");
      branch("feature");
    }
    // As a shallow clone at a later commit is: the old one isn't there.
    try (var files = Files.walk(dir.resolve("shared/.git"))) {
      for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
        file.toFile().setWritable(true);
        Files.delete(file);
      }
    }
    try (Git shared = nested("shared")) {
      write("shared/A.java", "a\nb\nc\n");
      commit(shared);

      assertThat(since("main").lines()).containsExactly(Map.entry("shared/A.java", lines(1, 2, 3)));
    }
  }

  @Test
  void aNestedRepositoryThatCantBeOpenedFailsOnlyWhenItHasSources() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nB\nc\nd\n");
    write("moved/.git", "gitdir: ../gone\n");
    write("moved/src/B.java", "a\n");

    for (String source : List.of("moved/src", "moved/src/B.java", ".")) {
      assertThatThrownBy(() -> sinceIn(source))
          .isInstanceOf(GradleException.class)
          .hasMessageContaining("this project has sources in " + dir.resolve("moved"))
          .hasMessageContaining("git worktree repair");
    }
    for (String source : List.of("src", "moved-too", "A.java")) {
      assertThat(sinceIn(source).lines()).containsExactly(Map.entry("A.java", lines(2)));
    }
  }

  private ChangedLines.Result sinceIn(String source) {
    return ChangedLines.since(
        dir.toFile(), "main", SETTING, ChangedLines.JAVA, List.of(dir.resolve(source).toFile()));
  }

  @Test
  void aReplacedLineCounts() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nB\nc\nd\n");
    commit("replace");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(2)));
  }

  @Test
  void aFileWithOnlyDeletionsHasNoChangedLines() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nd\n");
    commit("delete");

    var changed = since("main");
    assertThat(changed.lines()).isEmpty();
    assertThat(changed.touches("A.java")).isTrue();
  }

  @Test
  void theLinesOnEitherSideOfADeletionAreKeptApart() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nd\n");
    commit("delete b and c");

    var changed = since("main");

    assertThat(changed.besideDeletions()).containsExactly(Map.entry("A.java", lines(1, 2)));
    assertThat(changed.touches("A.java", 2, 2)).isTrue();
    assertThat(changed.touches("A.java", 3, 9)).isFalse();
    assertThat(changed.touches("B.java", 1, 9)).isFalse();
  }

  @Test
  void deletingTheFirstLineGivesNoLineZero() throws Exception {
    fourLinesOnABranch();
    write("A.java", "b\nc\nd\n");
    commit("delete a");

    assertThat(since("main").besideDeletions()).containsExactly(Map.entry("A.java", lines(1)));
  }

  @Test
  void aRangeIsTouchedByALineAnywhereInIt() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nb\nC\nd\n");
    commit("replace c");

    var changed = since("main");

    assertThat(changed.touches("A.java", 1, 4)).isTrue();
    assertThat(changed.touches("A.java", 3, 3)).isTrue();
    assertThat(changed.touches("A.java", 1, 2)).isFalse();
    assertThat(changed.touches("A.java", 4, 4)).isFalse();
  }

  @Test
  void anUncommittedEditCounts() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nb\nc\nd\ne\n");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(5)));
  }

  // Dated before the commit: a file as new as the index is always read.
  private void writeAnHourAgo(String path, String content) throws IOException {
    write(path, content);
    Files.setLastModifiedTime(dir.resolve(path), anHourAgo);
  }

  // Edits the index's entry, as git itself would write it.
  private void editEntry(String path, Consumer<DirCacheEntry> edit) throws IOException {
    DirCache index = git.getRepository().lockDirCache();
    edit.accept(index.getEntry(path));
    index.write();
    assertThat(index.commit()).isTrue();
  }

  // Git records the time a file's metadata last changed; JGit, which commits here, doesn't.
  private void recordChangeTime(String path) throws IOException {
    Path file = dir.resolve(path);
    if (file.getFileSystem().supportedFileAttributeViews().contains("unix")) {
      long changed = ((FileTime) Files.getAttribute(file, "unix:ctime")).toMillis();
      editEntry(path, entry -> entry.setCreationTime(changed));
    }
  }

  @Test
  void aFileTheIndexShowsAsUnchangedIsntRead() throws Exception {
    writeAnHourAgo("src/A.java", "a\nb\n");
    commit("base");
    branch("feature");
    // Only reading it could tell: the size and times are the ones the index recorded.
    writeAnHourAgo("src/A.java", "a\nB\n");
    recordChangeTime("src/A.java");

    assertThat(since("main").lines()).isEmpty();
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void anEditThatKeepsTheSizeAndModificationTimeCounts() throws Exception {
    writeAnHourAgo("src/A.java", "a\nb\n");
    commit("base");
    branch("feature");
    writeAnHourAgo("src/A.java", "a\nB\n");
    recordChangeTime("src/A.java");
    editEntry("src/A.java", entry -> entry.setCreationTime(entry.getCreationTime() - 1000));

    assertThat(since("main").lines()).containsExactly(Map.entry("src/A.java", lines(2)));
  }

  @Test
  void anEditThatKeepsTheSizeCounts() throws Exception {
    writeAnHourAgo("src/A.java", "a\nb\n");
    commit("base");
    branch("feature");
    write("src/A.java", "a\nB\n");

    assertThat(since("main").lines()).containsExactly(Map.entry("src/A.java", lines(2)));
  }

  @Test
  void anEditTooSoonAfterTheIndexWasWrittenToShowInTheTimeCounts() throws Exception {
    writeAnHourAgo("A.java", "a\nb\n");
    commit("base");
    branch("feature");
    writeAnHourAgo("A.java", "a\nB\n");
    recordChangeTime("A.java");
    Files.setLastModifiedTime(dir.resolve(".git/index"), anHourAgo);

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(2)));
  }

  @Test
  void anEditToAFileAssumedUnchangedCounts() throws Exception {
    writeAnHourAgo("A.java", "a\nb\n");
    commit("base");
    branch("feature");
    writeAnHourAgo("A.java", "a\nb\nc\n");
    recordChangeTime("A.java");
    editEntry("A.java", entry -> entry.setAssumeValid(true));

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(3)));
  }

  @Test
  void anEditToAFileInAMergeConflictCounts() throws Exception {
    writeAnHourAgo("A.java", "a\nb\n");
    commit("base");
    branch("feature");
    writeAnHourAgo("A.java", "a\nB\n");
    recordChangeTime("A.java");
    DirCache index = git.getRepository().lockDirCache();
    DirCacheEntry merged = index.getEntry("A.java");
    DirCacheEntry ours = new DirCacheEntry("A.java", DirCacheEntry.STAGE_2);
    ours.setFileMode(merged.getFileMode());
    ours.setLength(merged.getLength());
    ours.setLastModified(merged.getLastModifiedInstant());
    ours.setCreationTime(merged.getCreationTime());
    ours.setObjectId(merged.getObjectId());
    DirCacheBuilder builder = index.builder();
    builder.add(ours);
    assertThat(builder.commit()).isTrue();

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(2)));
  }

  @Test
  void anIndexThatCantBeReadGivesTheSameLines() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nb\nc\nd\ne\n");
    write("New.java", "x\n");
    Files.writeString(dir.resolve(".git/index"), "not an index, but longer than its header");

    assertThat(since("main").lines())
        .containsExactly(Map.entry("A.java", lines(5)), Map.entry("New.java", lines(1)));
  }

  @Test
  void anUntrackedFileCountsInFullAndAnIgnoredOneDoesnt() throws Exception {
    fourLinesOnABranch();
    write(".gitignore", "build/\n");
    write("New.java", "x\ny\nz\n");
    write("build/Generated.java", "noise\n");

    var changed = since("main").lines();

    assertThat(changed).containsEntry("New.java", lines(1, 2, 3));
    assertThat(changed).doesNotContainKey("build/Generated.java");
  }

  @Test
  void aRenamedFileCountsOnlyTheLinesEditedInIt() throws Exception {
    write("Big.java", "1\n2\n3\n4\n5\n6\n7\n8\n9\n10\n");
    commit("base");
    branch("feature");
    Files.delete(dir.resolve("Big.java"));
    write("Moved.java", "1\n2\n3\n4\nfive\n6\n7\n8\n9\n10\n");
    commit("move and edit");

    assertThat(since("main").lines()).containsExactly(Map.entry("Moved.java", lines(5)));
  }

  // Moves a package's files, each with its first line edited.
  private void moveAPackage(int files) throws Exception {
    String body = "// a\n// b\n// c\n// d\n// e\n// f\n// g\n// h\n";
    for (int file = 0; file < files; file++) {
      write("before/C" + file + ".java", "package before;\n// " + file + "\n" + body);
    }
    commit("base");
    branch("feature");
    for (int file = 0; file < files; file++) {
      Files.delete(dir.resolve("before/C" + file + ".java"));
      write("after/C" + file + ".java", "package after;\n// " + file + "\n" + body);
    }
  }

  // It took minutes when every pair of files compared walked the working tree again.
  @Test
  @Timeout(60)
  void movingHundredsOfFilesStillCountsOnlyTheLinesEditedInThem() throws Exception {
    moveAPackage(410);

    assertThat(since("main").lines())
        .hasSize(410)
        .allSatisfy(
            (file, changed) -> assertThat(changed).startsWith(1).hasSizeLessThanOrEqualTo(2));
  }

  @Test
  void gitsOwnRenameLimitIsKept() throws Exception {
    var config = git.getRepository().getConfig();
    config.setInt("diff", null, "renameLimit", 1);
    config.save();
    moveAPackage(2);

    assertThat(since("main").lines())
        .hasSize(2)
        .allSatisfy((file, changed) -> assertThat(changed).hasSize(10));
  }

  @Test
  void whatTheBaseBranchGainedAfterTheBranchPointDoesntCount() throws Exception {
    fourLinesOnABranch();
    git.checkout().setName("main").call();
    write("B.java", "later\n");
    commit("main moves on");
    git.checkout().setName("feature").call();

    assertThat(since("main").lines()).isEmpty();
    assertThat(since("main").mergeBase()).hasSize(40);
  }

  @Test
  void aCrlfCheckoutOfUnchangedLfFilesChangesNothingWithAutoCrlf() throws Exception {
    var config = git.getRepository().getConfig();
    config.setString("core", null, "autocrlf", "true");
    config.save();
    write("A.java", "a\nb\nc\n");
    commit("base");
    branch("feature");
    // What a Windows checkout writes: the same lines, CRLF endings.
    write("A.java", "a\r\nb\r\nc\r\n");

    var changed = since("main");
    assertThat(changed.lines()).isEmpty();
    assertThat(changed.touches("A.java")).isFalse();
  }

  // A seven-line file committed with LF endings, then a feature branch.
  private void sevenLinesOnABranch() throws Exception {
    write("A.java", "1\n2\n3\n4\n5\n6\n7\n");
    commit("base");
    branch("feature");
  }

  @Test
  void aCrlfWorkingTreeWithAttributesAndNoAutoCrlfChangesNothing() throws Exception {
    write(".gitattributes", "* text=auto eol=crlf\n");
    write("A.java", "1\n2\n3\n4\n5\n6\n7\n");
    commit("base");
    branch("feature");
    write("A.java", "1\r\n2\r\n3\r\n4\r\n5\r\n6\r\n7\r\n");

    assertThat(since("main").lines()).isEmpty();
  }

  @Test
  void aCrlfWorkingTreeThatGitConfigCantExplainChangesNothing() throws Exception {
    sevenLinesOnABranch();
    write("A.java", "1\r\n2\r\n3\r\n4\r\n5\r\n6\r\n7\r\n");

    assertThat(since("main").lines()).isEmpty();
  }

  @Test
  void onlyTheEditedLineCountsInACrlfWorkingTree() throws Exception {
    sevenLinesOnABranch();
    write("A.java", "1\r\n2\r\n3\r\n4\r\nfive\r\n6\r\n7\r\n");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(5)));
  }

  @Test
  void aSourceWithANulIsComparedLikeAnyOther() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nb\n// \0\nc\nd\n");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(3)));
  }

  @Test
  void aCarriageReturnAloneEndsALineAsItDoesForTheCompiler() throws Exception {
    write("A.java", "a\rb\nc\n");
    commit("base");
    branch("feature");
    write("A.java", "a\rb\nc\nnew\r");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(4)));
  }

  @Test
  void linesAreNumberedAsTheCompilerDoesAfterDoubledCarriageReturns() throws Exception {
    write("A.java", "a\r\r\nb\r\r\n");
    commit("base");
    branch("feature");
    write("A.java", "a\r\r\nX\r\r\n");

    // Each \r\r\n ends two lines: a is line 1, X line 3.
    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(3)));
  }

  // JGit looks for a carriage return alone in the first 8,000 bytes only.
  @Test
  void aCarriageReturnFarIntoAFileStillNumbersLinesAsTheCompilerDoes() throws Exception {
    String start = "x".repeat(20_000) + "\n// a\rb\n";
    write("A.java", start);
    commit("base");
    branch("feature");
    write("A.java", start + "new\n");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(4)));
  }

  @Test
  void repairingDoubledCarriageReturnsChangesNothing() throws Exception {
    write("A.java", "a\r\r\nb\r\r\nc\r\r\n");
    commit("base");
    branch("feature");

    for (String ending : List.of("\n", "\r\n")) {
      write("A.java", "a\nb\nc\n".replace("\n", ending));
      assertThat(since("main").touches("A.java")).isFalse();
    }
  }

  @Test
  void autocrlfDoesntHideCarriageReturnsTheCompilerCounts() throws Exception {
    // Far enough in that git doesn't take the file for binary, and converts it.
    String start = "x".repeat(20_000) + "\n// a\r\r\nb\r\r\n";
    write("A.java", start);
    commit("base");
    branch("feature");
    var config = git.getRepository().getConfig();
    config.setString("core", null, "autocrlf", "true");
    config.save();
    write("A.java", start + "new\n");

    var changed = since("main");
    assertThat(changed.lines()).containsExactly(Map.entry("A.java", lines(6)));
    assertThat(changed.besideDeletions()).isEmpty();
  }

  @Test
  void aUtf16SourceKeepsItsLineNumbers() throws Exception {
    for (var charset : List.of(StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE)) {
      for (String mark : List.of("", "\uFEFF")) {
        String path = charset.name() + mark.length() + ".java";
        Files.writeString(dir.resolve(path), mark + "a\r\nb\r\nc\r\nd\r\n", charset);
      }
    }
    commit("base");
    branch("feature");
    for (var charset : List.of(StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE)) {
      for (String mark : List.of("", "\uFEFF")) {
        String path = charset.name() + mark.length() + ".java";
        Files.writeString(dir.resolve(path), mark + "a\r\nb\r\nC\r\nd\r\n", charset);
      }
    }

    assertThat(since("main").lines())
        .hasSize(4)
        .allSatisfy((path, l) -> assertThat(l).isEqualTo(lines(3)));
  }

  @Test
  void aSourceOver50MegabytesIsLeftOut() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nB\nc\nd\n");
    write("Huge.java", "x".repeat(50 * 1024 * 1024) + "\n");

    assertThat(since("main").lines()).containsOnlyKeys("A.java");
  }

  @Test
  void groovyEndsLinesAtLineFeedsOnly() throws Exception {
    write("A.groovy", "a\r\r\nb\rb\r\r\nc\r\r\n");
    commit("base");
    branch("feature");
    write("A.groovy", "a\r\r\nb\rb\r\r\nC\r\r\n");

    var changed = ChangedLines.since(dir.toFile(), "main", SETTING, ChangedLines.JVM, List.of());
    assertThat(changed.lines()).containsExactly(Map.entry("A.groovy", lines(3)));
  }

  @Test
  void trailingBlanksAndAMissingFinalNewlineAreNotChanges() throws Exception {
    sevenLinesOnABranch();
    write("A.java", "1\n2\n3  \n4\n5\n6\n7");

    assertThat(since("main").lines()).isEmpty();
  }

  @Test
  void aTrackedFileThatGitignoreNamesIsNotCounted() throws Exception {
    write("Keep.java", "a\n");
    commit("tracked before it was ignored");
    branch("feature");
    write(".gitignore", "Keep.java\n");
    write("Keep.java", "a\nb\n");

    assertThat(since("main").lines()).doesNotContainKey("Keep.java");
  }

  @Test
  void onlyJavaFilesAreCounted() throws Exception {
    fourLinesOnABranch();
    write("README.md", "docs\n");
    write("src/main/resources/app.yaml", "a: 1\n");
    write("A.java", "a\nb\nc\nd\ne\n");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(5)));
  }

  @Test
  void aLinkedWorktreeIsItsOwnWorkTree(@TempDir Path linked) throws Exception {
    fourLinesOnABranch();
    git.checkout().setName("main").call();
    // What `git worktree add` leaves: a .git file pointing at a per-worktree directory.
    Path admin = dir.resolve(".git/worktrees/linked");
    Files.createDirectories(admin);
    Files.writeString(admin.resolve("HEAD"), "ref: refs/heads/feature\n");
    Files.writeString(admin.resolve("commondir"), "../..\n");
    Files.writeString(admin.resolve("gitdir"), linked.resolve(".git").toAbsolutePath() + "\n");
    Files.writeString(linked.resolve(".git"), "gitdir: " + admin.toAbsolutePath() + "\n");
    Files.writeString(linked.resolve("A.java"), "a\nb\nc\nd\ne\n");

    var result = since(linked.toFile(), "main", SETTING);

    assertThat(result.workTree().toPath().toRealPath()).isEqualTo(linked.toRealPath());
    assertThat(result.lines()).containsExactly(Map.entry("A.java", lines(5)));
  }

  @Test
  void aRenameWithAnUncommittedEditCountsOnlyTheEditedLine() throws Exception {
    StringBuilder text = new StringBuilder();
    for (int line = 1; line <= 30; line++) {
      text.append("line ").append(line).append('\n');
    }
    write("Big.java", text.toString());
    commit("base");
    branch("feature");
    Files.move(dir.resolve("Big.java"), dir.resolve("Moved.java"));
    write("Moved.java", text.toString().replace("line 19\n", "nineteen\n"));

    assertThat(since("main").lines()).containsExactly(Map.entry("Moved.java", lines(19)));
  }

  @Test
  void aBranchWithNoCommonHistoryWithTheReferenceSaysSo() throws Exception {
    write("A.java", "a\n");
    commit("one");
    git.checkout().setOrphan(true).setName("unrelated").call();
    write("B.java", "b\n");
    commit("unrelated");

    assertThatThrownBy(() -> since("main"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("no common history");
  }

  @Test
  void aPullRequestMergeCommitCountsOnlyWhatThePullRequestAdds() throws Exception {
    write("A.java", "a\nb\nc\nd\n");
    commit("base");
    branch("feature");
    write("A.java", "a\nB\nc\nd\n");
    commit("the pull request's change");
    git.checkout().setName("main").call();
    write("Later.java", "x\ny\n");
    commit("main moves on");
    // What actions/checkout builds: main's tip plus the pull request, on a commit of its own,
    // while main itself stays where it is.
    branch("merge");
    git.merge()
        .include(git.getRepository().resolve("feature"))
        .setFastForward(org.eclipse.jgit.api.MergeCommand.FastForwardMode.NO_FF)
        .setCommit(true)
        .call();

    var changed = since("main").lines();

    assertThat(changed).containsExactly(Map.entry("A.java", lines(2)));
  }

  @Test
  void theWorkTreeMayBeAboveTheProjectDirectory() throws Exception {
    write("sub/A.java", "a\n");
    commit("base");
    branch("feature");
    write("sub/A.java", "a\nb\n");

    var result = since(dir.resolve("sub").toFile(), "main", SETTING);

    assertThat(result.workTree().toPath()).isEqualTo(dir);
    assertThat(result.lines()).containsExactly(Map.entry("sub/A.java", lines(2)));
  }

  @Test
  void aDeletionCutsIntoADeclarationUnlessItTookWholeMembers() throws Exception {
    String member = "  @One\n  @Two\n  A a;\n\n";
    String kept = "  @One\n  @Three\n  B b;\n}\n";
    write("A.java", "class A {\n" + member + kept);
    write("B.java", "class B {\n  // Why.\n" + kept);
    write("C.java", "class C {\n  void c() {\n  } // d\n\n" + kept);
    write("D.java", "class D {\n  @Four(\"http://a;\")\n" + kept);
    write("E.java", "class E {\n" + kept);
    commit("base");
    branch("feature");
    write("A.java", "class A {\n" + kept);
    write("B.java", "class B {\n" + kept);
    write("C.java", "class C {\n" + kept);
    write("D.java", "class D {\n" + kept);
    write("E.java", "class E {\n" + kept.replace("  @Three\n", ""));

    var changed = since("main");

    // Whichever of A.java's two equal annotations the diff keeps, one whole field is gone.
    assertThat(changed.cuts())
        .containsExactly(Map.entry("D.java", lines(2)), Map.entry("E.java", lines(3)));
    assertThat(changed.touches("A.java", new DeclarationLines(2, 4))).isFalse();
    assertThat(changed.touches("E.java", new DeclarationLines(2, 3))).isTrue();
    assertThat(changed.besideDeletions()).hasSize(5);
  }

  // A diff can place each deletion several lines higher or lower, where it seems to cut a member.
  @ParameterizedTest
  @ValueSource(
      strings = {
        "  int b =\n      1;\n|  int a =\n      1;\n|",
        "|  @One\n  @Two\n  @Three\n  A a;\n\n|  @One\n  @Two\n  B b;\n",
        "  void b(\n      int i,\n      int j) {}\n|  void a(\n      int i,\n      int j) {}\n|",
      })
  void aWholeMemberThatEndsOrStartsLikeItsNeighbourIsNoCut(String members) throws Exception {
    String[] parts = members.split("\\|", -1);
    write("A.java", "class A {\n" + String.join("", parts) + "}\n");
    commit("base");
    branch("feature");
    write("A.java", "class A {\n" + parts[0] + parts[2] + "}\n");

    var changed = since("main");

    assertThat(changed.besideDeletions()).containsOnlyKeys("A.java");
    assertThat(changed.cuts()).isEmpty();
  }

  @Test
  void aReferenceGitCantFindNamesTheSettingAndTheReference() throws Exception {
    fourLinesOnABranch();

    assertThatThrownBy(() -> since("origin/mian"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining(SETTING + " is origin/mian, which git can't find")
        .satisfies(e ->
            assertQuoted(
                Troubleshooting.UNKNOWN_REFERENCE,
                String.valueOf(e.getMessage()).replace("origin/mian", "origin/main")));
  }

  @Test
  void aMalformedReferenceNamesTheSettingToo() throws Exception {
    fourLinesOnABranch();

    assertThatThrownBy(() -> since(dir.toFile(), "main..HEAD", "sterling.spotbugs.newCodeFrom"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("sterling.spotbugs.newCodeFrom is main..HEAD");
  }

  @Test
  void aReferenceToWhatIsNoCommitIsReportedLikeAnUnknownOne() throws Exception {
    fourLinesOnABranch();

    for (String ref : List.of("main^{tree}", "main:A.java")) {
      assertThatThrownBy(() -> since(ref))
          .isInstanceOf(GradleException.class)
          .hasMessageContaining(SETTING + " is " + ref + ", which git can't find");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"@{upstream}", "@{u}", "HEAD@{upstream}", "@@{u}", "feature@{UPSTREAM}"})
  void anUpstreamIsTheBranchesOwnOrIsReportedAsUnknown(String ref) throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nB\nc\nd\n");
    commit("change");

    assertThatThrownBy(() -> since(ref))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining(SETTING + " is " + ref + ", which git can't find");

    var config = git.getRepository().getConfig();
    config.setString("branch", "feature", "remote", ".");
    config.setString("branch", "feature", "merge", "refs/heads/main");
    config.save();
    assertThat(since(ref).lines()).containsExactly(Map.entry("A.java", lines(2)));

    config.setString("remote", "origin", "url", "https://example.com/a.git");
    config.setString("remote", "origin", "fetch", "+refs/heads/*:refs/remotes/origin/*");
    config.setString("branch", "feature", "remote", "origin");
    config.save();
    assertThatThrownBy(() -> since(ref)).hasMessageContaining("which git can't find");
    var update = git.getRepository().updateRef("refs/remotes/origin/main");
    update.setNewObjectId(git.getRepository().resolve("main"));
    update.update();
    assertThat(since(ref).lines()).containsExactly(Map.entry("A.java", lines(2)));
  }

  @Test
  void anUpstreamsSuffixCountsAndAnotherAtSignFormIsNeverHead() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nB\nc\nd\n");
    commit("change");
    var config = git.getRepository().getConfig();
    config.setString("branch", "main", "remote", ".");
    config.setString("branch", "main", "merge", "refs/heads/feature");
    config.save();

    assertThat(since("main@{u}~1").lines()).containsExactly(Map.entry("A.java", lines(2)));
    assertThatThrownBy(() -> since("@{push}")).hasMessageContaining("which git can't find");
    git.checkout().setName(ObjectId.toString(git.getRepository().resolve("HEAD"))).call();
    assertThatThrownBy(() -> since("@{u}")).hasMessageContaining("which git can't find");
  }

  @Test
  void aRepositoryWithSha256NamesSaysItCantBeRead() throws Exception {
    fourLinesOnABranch();
    var config = git.getRepository().getConfig();
    config.setString("extensions", null, "objectFormat", "sha256");
    config.save();

    assertThatThrownBy(() -> since("main"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining(SETTING + " can't be used in " + dir)
        .hasMessageContaining("SHA-256");
  }

  @Test
  void aNestedRepositoryWithSha256NamesSaysItCantBeRead() throws Exception {
    fourLinesOnABranch();
    try (Git nested = Git.init().setDirectory(dir.resolve("nested").toFile()).call()) {
      write("nested/B.java", "a\n");
      var config = nested.getRepository().getConfig();
      config.setString("extensions", null, "objectFormat", "sha256");
      config.save();
    }

    assertThatThrownBy(() -> sinceIn("nested"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining(SETTING + " can't be used in " + dir.resolve("nested"))
        .hasMessageContaining("SHA-256");
    assertThat(sinceIn("A.java").lines()).isEmpty();
  }

  @Test
  void aCloneThatLacksAnOldFileSaysHowToFetchIt() throws Exception {
    fourLinesOnABranch();
    var blob = String.valueOf(ObjectId.toString(git.getRepository().resolve("main:A.java")));
    write("A.java", "a\nB\nc\nd\n");
    // As in a partial clone, which has every commit but not each file's old content.
    Path object =
        dir.resolve(".git/objects").resolve(blob.substring(0, 2)).resolve(blob.substring(2));
    // Git makes it read-only, and Windows doesn't delete such a file.
    assertThat(object.toFile().setWritable(true)).isTrue();
    Files.delete(object);

    assertThatThrownBy(() -> since("main"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining(SETTING + " is main, but the clone of " + dir + " lacks a file")
        .hasMessageContaining("`git diff --merge-base main`");
  }

  @Test
  void aDirectoryOutsideAnyWorkTreeSaysSo(@TempDir Path elsewhere) {
    assertThatThrownBy(() -> since(elsewhere.toFile(), "main", SETTING))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("needs a git work tree")
        .satisfies(e ->
            assertQuoted(
                Troubleshooting.NO_WORK_TREE,
                String.valueOf(e.getMessage()).replace(elsewhere.toString(), "/work/build-dir")));
  }

  @Test
  void aShallowCloneWithoutAMergeBaseTellsToFetchTheHistory(@TempDir Path clones) throws Exception {
    write("A.java", "a\n");
    commit("one");
    write("A.java", "a\nb\n");
    commit("two");
    branch("feature");
    write("A.java", "a\nb\nc\n");
    commit("three");
    Path shallow = clones.resolve("shallow");
    try (Git clone =
        Git.cloneRepository()
            .setURI(dir.toUri().toString())
            .setDirectory(shallow.toFile())
            .setDepth(1)
            .setBranchesToClone(List.of("refs/heads/main", "refs/heads/feature"))
            .setBranch("refs/heads/feature")
            .call()) {
      assertThat(clone.getRepository().getObjectDatabase().getShallowCommits()).isNotEmpty();
    }

    assertThatThrownBy(() -> since(shallow.toFile(), "origin/main", SETTING))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("shallow clone")
        .hasMessageContaining("fetch-depth: 0")
        .satisfies(
            e -> assertQuoted(Troubleshooting.SHALLOW_CLONE, String.valueOf(e.getMessage())));
  }

  // The message links to its entry, and the page quotes the rest whole, so a search finds it.
  private static void assertQuoted(Troubleshooting entry, String message) throws IOException {
    String link = " See " + Troubleshooting.PAGE + "#" + entry.anchor();
    assertThat(message).endsWith(link);
    String quote = "```text\n" + message.substring(0, message.length() - link.length()) + "\n```";
    String page =
        Files.readString(
            Path.of(System.getProperty("sterling.guide"), "troubleshooting.md"),
            StandardCharsets.UTF_8);
    assertThat(page).contains(quote);
    // Under the linked heading, the last before the quote, slugged as DocsTest does.
    String before = page.substring(0, page.indexOf(quote));
    int start = before.lastIndexOf("\n### ") + 5;
    String heading = before.substring(start, before.indexOf('\n', start));
    assertThat(heading.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 _-]", "").replace(' ', '-'))
        .isEqualTo(entry.anchor());
  }
}
