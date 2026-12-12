package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.eclipse.jgit.api.errors.CanceledException;
import org.eclipse.jgit.diff.ContentSource;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.diff.RenameDetector;
import org.eclipse.jgit.errors.AmbiguousObjectException;
import org.eclipse.jgit.errors.RevisionSyntaxException;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.filter.PathSuffixFilter;
import org.eclipse.jgit.util.io.DisabledOutputStream;
import org.gradle.api.GradleException;
import org.jspecify.annotations.Nullable;

/**
 * The lines changed since a git reference, for new-code coverage.
 *
 * <p>A line is changed when it's in a {@code .java} file, on the new side of a diff from the merge
 * base of the reference and {@code HEAD} to the working tree. That counts commits on this branch,
 * uncommitted edits and files git doesn't know yet, and leaves out files {@code .gitignore} names
 * (even tracked ones) and anything the reference's branch gained after the merge base. A renamed
 * file counts only the lines edited in it, and a line that differs only in its line ending or
 * trailing blanks isn't changed.
 */
final class ChangedLines {
  /**
   * The changed lines.
   *
   * @param mergeBase the merge base's commit ID
   * @param workTree the work tree's root directory
   * @param lines each changed file's changed line numbers (1-based, on the new side), by its path
   *     relative to the work tree with {@code /} separators; files with no changed line are left
   *     out
   */
  record Result(String mergeBase, File workTree, Map<String, SortedSet<Integer>> lines) {}

  private static final String WHOLE_PROJECT =
      " To measure the whole project instead, leave it unset.";

  private ChangedLines() {}

  /**
   * Finds the lines changed since a reference.
   *
   * @param projectDir a directory in the git work tree, usually the project's
   * @param ref the reference: a branch, tag, remote-tracking branch or commit
   * @return the merge base, the work tree and the changed lines
   * @throws GradleException if the directory isn't in a git work tree, the reference isn't found,
   *     or a shallow clone has no merge base with it
   */
  static Result since(File projectDir, String ref) {
    try (Repository repository = open(projectDir);
        RevWalk walk = new RevWalk(repository)) {
      ObjectId reference = resolve(repository, ref);
      if (reference == null) {
        throw new GradleException(
            Troubleshooting.UNKNOWN_REFERENCE.after(
                "sterling.coverage.newCodeFrom is "
                    + ref
                    + ", which git can't find. Fetch it, or set the setting to a reference that"
                    + " exists."
                    + WHOLE_PROJECT));
      }
      ObjectId head = repository.resolve("HEAD");
      if (head == null) {
        throw new GradleException(
            "sterling.coverage.newCodeFrom is "
                + ref
                + ", but the repository has no commits yet to compare it with.");
      }
      RevCommit base = mergeBase(repository, walk, reference, head, ref);
      return new Result(base.name(), repository.getWorkTree(), diff(repository, base));
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read the git repository of " + projectDir, e);
    }
  }

  // Null when git doesn't know the reference; an ambiguous or malformed one is reported the same.
  private static @Nullable ObjectId resolve(Repository repository, String ref) throws IOException {
    try {
      return repository.resolve(ref + "^{commit}");
    } catch (AmbiguousObjectException | RevisionSyntaxException e) {
      return null;
    }
  }

  private static Repository open(File projectDir) throws IOException {
    FileRepositoryBuilder builder = new FileRepositoryBuilder().findGitDir(projectDir);
    if (builder.getGitDir() == null) {
      throw notInRepository(projectDir);
    }
    Repository repository = builder.setMustExist(true).build();
    if (repository.getWorkTree() == null || repository.isBare()) {
      repository.close();
      throw notInRepository(projectDir);
    }
    return repository;
  }

  private static GradleException notInRepository(File projectDir) {
    return new GradleException(
        Troubleshooting.NO_WORK_TREE.after(
            "sterling.coverage.newCodeFrom needs a git work tree, and "
                + projectDir
                + " isn't in one."
                + WHOLE_PROJECT));
  }

  private static RevCommit mergeBase(
      Repository repository, RevWalk walk, ObjectId reference, ObjectId head, String ref)
      throws IOException {
    walk.setRevFilter(RevFilter.MERGE_BASE);
    walk.markStart(walk.parseCommit(reference));
    walk.markStart(walk.parseCommit(head));
    RevCommit base = walk.next();
    if (base != null) {
      return base;
    }
    String shallow =
        repository.getObjectDatabase().getShallowCommits().isEmpty()
            ? "This branch and " + ref + " have no common history."
            : "This is a shallow clone, which has no history back to where it left "
                + ref
                + ". Fetch the full history (in GitHub Actions, `fetch-depth: 0` on checkout).";
    throw new GradleException(
        Troubleshooting.SHALLOW_CLONE.after(
            "sterling.coverage.newCodeFrom is " + ref + ". " + shallow + WHOLE_PROJECT));
  }

  private static Map<String, SortedSet<Integer>> diff(Repository repository, RevCommit base)
      throws IOException {
    Map<String, SortedSet<Integer>> changed = new TreeMap<>();
    try (ObjectReader reader = repository.newObjectReader();
        DiffFormatter formatter = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
      formatter.setRepository(repository);
      // JGit skips .gitattributes' eol, so a CRLF checkout would be all new; trailing blanks too.
      formatter.setDiffComparator(RawTextComparator.WS_IGNORE_TRAILING);
      // The formatter's own detector reads blobs only, and an uncommitted file has none.
      formatter.setDetectRenames(false);
      // Coverage maps only Java sources, so other files are never hashed or diffed.
      formatter.setPathFilter(PathSuffixFilter.create(".java"));
      var before = new CanonicalTreeParser(null, reader, base.getTree());
      List<DiffEntry> entries = formatter.scan(before, new FileTreeIterator(repository));
      for (DiffEntry entry : detectRenames(repository, reader, entries)) {
        if (entry.getChangeType() == DiffEntry.ChangeType.DELETE) {
          continue;
        }
        SortedSet<Integer> lines = new TreeSet<>();
        for (Edit edit : formatter.toFileHeader(entry).toEditList()) {
          for (int line = edit.getBeginB() + 1; line <= edit.getEndB(); line++) {
            lines.add(line);
          }
        }
        if (!lines.isEmpty()) {
          changed.put(entry.getNewPath(), lines);
        }
      }
    }
    return changed;
  }

  // Pairs the deleted and added files by content, reading the new side from the working tree.
  private static List<DiffEntry> detectRenames(
      Repository repository, ObjectReader reader, List<DiffEntry> entries) throws IOException {
    RenameDetector renames = new RenameDetector(repository);
    renames.addAll(entries);
    try {
      return renames.compute(
          new ContentSource.Pair(
              ContentSource.create(reader), ContentSource.create(new FileTreeIterator(repository))),
          NullProgressMonitor.INSTANCE);
    } catch (CanceledException e) {
      // NullProgressMonitor never cancels.
      throw new IllegalStateException(e);
    }
  }
}
