package dev.balakmran.sterling;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.PersonIdent;

/** A git repository in a test directory, built with JGit so no {@code git} binary is needed. */
final class GitRepo implements AutoCloseable {
  private static final PersonIdent AUTHOR = new PersonIdent("Sterling", "sterling@example.com");

  private final Git git;
  private final Path dir;

  /** Creates a repository whose first branch is {@code main}. */
  GitRepo(Path dir) {
    this.dir = dir;
    try {
      git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call();
    } catch (GitAPIException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Writes a file, creating its directories. */
  GitRepo write(String path, String content) {
    try {
      Path file = dir.resolve(path);
      Files.createDirectories(file.getParent());
      Files.writeString(file, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return this;
  }

  /** Commits every change, deletions included. */
  GitRepo commitAll(String message) {
    try {
      git.add().addFilepattern(".").call();
      git.add().setUpdate(true).addFilepattern(".").call();
      git.commit().setMessage(message).setAuthor(AUTHOR).setCommitter(AUTHOR).setSign(false).call();
    } catch (GitAPIException e) {
      throw new IllegalStateException(e);
    }
    return this;
  }

  /** Creates a branch at the current commit and switches to it. */
  GitRepo branch(String name) {
    try {
      git.checkout().setCreateBranch(true).setName(name).call();
    } catch (GitAPIException e) {
      throw new IllegalStateException(e);
    }
    return this;
  }

  @Override
  public void close() {
    git.close();
  }
}
