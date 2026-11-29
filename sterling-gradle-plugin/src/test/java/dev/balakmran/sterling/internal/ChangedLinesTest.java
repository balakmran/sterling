package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.PersonIdent;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChangedLinesTest {
  private static final PersonIdent AUTHOR = new PersonIdent("Sterling", "sterling@example.com");

  @TempDir Path dir;
  private Git git;

  @BeforeEach
  void init() throws GitAPIException {
    git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call();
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
    return ChangedLines.since(dir.toFile(), ref);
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

    assertThat(since("main").lines()).isEmpty();
  }

  @Test
  void anUncommittedEditCounts() throws Exception {
    fourLinesOnABranch();
    write("A.java", "a\nb\nc\nd\ne\n");

    assertThat(since("main").lines()).containsExactly(Map.entry("A.java", lines(5)));
  }

  @Test
  void anUntrackedFileCountsInFullAndAnIgnoredOneDoesnt() throws Exception {
    fourLinesOnABranch();
    write(".gitignore", "*.log\n");
    write("New.java", "x\ny\nz\n");
    write("debug.log", "noise\n");

    var changed = since("main").lines();

    assertThat(changed).containsEntry("New.java", lines(1, 2, 3));
    assertThat(changed).doesNotContainKey("debug.log");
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

    assertThat(since("main").lines()).isEmpty();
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

    var result = ChangedLines.since(dir.resolve("sub").toFile(), "main");

    assertThat(result.workTree().toPath()).isEqualTo(dir);
    assertThat(result.lines()).containsExactly(Map.entry("sub/A.java", lines(2)));
  }

  @Test
  void aReferenceGitCantFindNamesTheSettingAndTheReference() throws Exception {
    fourLinesOnABranch();

    assertThatThrownBy(() -> since("origin/mian"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("sterling.coverage.newCodeFrom is origin/mian, which git can't find");
  }

  @Test
  void aDirectoryOutsideAnyWorkTreeSaysSo(@TempDir Path elsewhere) {
    assertThatThrownBy(() -> ChangedLines.since(elsewhere.toFile(), "main"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("needs a git work tree");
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

    assertThatThrownBy(() -> ChangedLines.since(shallow.toFile(), "origin/main"))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("shallow clone")
        .hasMessageContaining("fetch-depth: 0");
  }
}
