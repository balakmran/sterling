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
import org.eclipse.jgit.treewalk.filter.OrTreeFilter;
import org.eclipse.jgit.treewalk.filter.PathSuffixFilter;
import org.eclipse.jgit.treewalk.filter.TreeFilter;
import org.eclipse.jgit.util.io.DisabledOutputStream;
import org.gradle.api.GradleException;
import org.jspecify.annotations.Nullable;

/**
 * The lines changed since a git reference, for the gates that apply to new code only.
 *
 * <p>A line is changed when it's in a {@code .java} file, on the new side of a diff from the merge
 * base of the reference and {@code HEAD} to the working tree. That counts commits on this branch,
 * uncommitted edits and files git doesn't know yet, and leaves out files {@code .gitignore} names
 * (even tracked ones) and anything the reference's branch gained after the merge base. A renamed
 * file counts only the lines edited in it, and a line that differs only in its line ending or
 * trailing blanks isn't changed.
 *
 * <p>A deletion leaves no line of its own, so it isn't among the changed lines. The lines on either
 * side of it are kept apart, for findings: deleting a null check can cause one on the next line.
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
   * @param besideDeletions the lines just before and after each deletion, by file as in {@code
   *     lines}
   */
  record Result(
      String mergeBase,
      File workTree,
      Map<String, SortedSet<Integer>> lines,
      Map<String, SortedSet<Integer>> besideDeletions) {

    /**
     * Whether a range of lines has one that changed or is beside a deletion.
     *
     * @param path the file's path relative to the work tree
     * @param start the first line, 1-based
     * @param end the last line
     * @return true when the change touched the range
     */
    boolean touches(String path, int start, int end) {
      return within(lines, path, start, end) || within(besideDeletions, path, start, end);
    }

    /**
     * Whether a file has a changed line or a deletion. A file only renamed has neither.
     *
     * @param path the file's path relative to the work tree
     * @return true when its content changed
     */
    boolean touches(String path) {
      return lines.containsKey(path) || besideDeletions.containsKey(path);
    }

    private static boolean within(
        Map<String, SortedSet<Integer>> byFile, String path, int start, int end) {
      SortedSet<Integer> numbers = byFile.get(path);
      if (numbers == null) {
        return false;
      }
      SortedSet<Integer> from = numbers.tailSet(start);
      return !from.isEmpty() && from.first() <= end;
    }
  }

  // Git's own default; JGit's is 400. Its memory use grows with the square of the files moved.
  private static final int RENAME_LIMIT = 1000;

  private static final String WHOLE_PROJECT =
      " To check the whole project instead, leave it unset.";

  /** The suffix of the sources a compile finding or a coverage threshold is about. */
  static final List<String> JAVA = List.of(".java");

  /**
   * The suffixes of the sources SpotBugs may name, since it analyses any JVM language's classes.
   */
  static final List<String> JVM = List.of(".java", ".kt", ".groovy", ".scala");

  private ChangedLines() {}

  /**
   * Finds the lines of Java sources changed since a reference.
   *
   * @param projectDir a directory in the git work tree, usually the project's
   * @param ref the reference
   * @param setting the setting that names it, for the error messages
   * @return the merge base, the work tree and the changed lines
   * @throws GradleException as {@link #since(File, String, String, List)} does
   */
  static Result since(File projectDir, String ref, String setting) {
    return since(projectDir, ref, setting, JAVA);
  }

  /**
   * Finds the lines changed since a reference.
   *
   * @param projectDir a directory in the git work tree, usually the project's
   * @param ref the reference: a branch, tag, remote-tracking branch or commit
   * @param setting the setting that names it, for the error messages, such as {@code
   *     sterling.coverage.newCodeFrom}
   * @param suffixes the suffixes of the files to compare; others are never hashed or diffed
   * @return the merge base, the work tree and the changed lines
   * @throws GradleException if the directory isn't in a git work tree, the reference isn't found,
   *     or a shallow clone has no merge base with it
   */
  static Result since(File projectDir, String ref, String setting, List<String> suffixes) {
    try (Repository repository = open(projectDir, setting);
        RevWalk walk = new RevWalk(repository)) {
      ObjectId reference = resolve(repository, ref);
      if (reference == null) {
        throw new GradleException(
            Troubleshooting.UNKNOWN_REFERENCE.after(
                setting
                    + " is "
                    + ref
                    + ", which git can't find. Fetch it, or set the setting to a reference that"
                    + " exists."
                    + WHOLE_PROJECT));
      }
      ObjectId head = repository.resolve("HEAD");
      if (head == null) {
        throw new GradleException(
            setting + " is " + ref + ", but the repository has no commits yet to compare it with.");
      }
      RevCommit base = mergeBase(repository, walk, reference, head, ref, setting);
      return diff(repository, base, suffixes);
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

  private static Repository open(File projectDir, String setting) throws IOException {
    FileRepositoryBuilder builder = new FileRepositoryBuilder().findGitDir(projectDir);
    if (builder.getGitDir() == null) {
      throw notInRepository(projectDir, setting);
    }
    Repository repository = builder.setMustExist(true).build();
    if (repository.getWorkTree() == null || repository.isBare()) {
      repository.close();
      throw notInRepository(projectDir, setting);
    }
    return repository;
  }

  private static GradleException notInRepository(File projectDir, String setting) {
    return new GradleException(
        Troubleshooting.NO_WORK_TREE.after(
            setting
                + " needs a git work tree, and "
                + projectDir
                + " isn't in one."
                + WHOLE_PROJECT));
  }

  private static RevCommit mergeBase(
      Repository repository,
      RevWalk walk,
      ObjectId reference,
      ObjectId head,
      String ref,
      String setting)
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
            setting + " is " + ref + ". " + shallow + WHOLE_PROJECT));
  }

  private static Result diff(Repository repository, RevCommit base, List<String> suffixes)
      throws IOException {
    Map<String, SortedSet<Integer>> changed = new TreeMap<>();
    Map<String, SortedSet<Integer>> besideDeletions = new TreeMap<>();
    try (ObjectReader reader = repository.newObjectReader();
        DiffFormatter formatter = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
      formatter.setRepository(repository);
      // JGit skips .gitattributes' eol, so a CRLF checkout would be all new; trailing blanks too.
      formatter.setDiffComparator(RawTextComparator.WS_IGNORE_TRAILING);
      // The formatter's own detector reads blobs only, and an uncommitted file has none.
      formatter.setDetectRenames(false);
      List<TreeFilter> filters =
          suffixes.stream().<TreeFilter>map(PathSuffixFilter::create).toList();
      formatter.setPathFilter(filters.size() == 1 ? filters.get(0) : OrTreeFilter.create(filters));
      var before = new CanonicalTreeParser(null, reader, base.getTree());
      List<DiffEntry> entries = formatter.scan(before, new IndexedTreeIterator(repository));
      for (DiffEntry entry : detectRenames(repository, reader, entries)) {
        if (entry.getChangeType() == DiffEntry.ChangeType.DELETE) {
          continue;
        }
        SortedSet<Integer> lines = new TreeSet<>();
        SortedSet<Integer> beside = new TreeSet<>();
        for (Edit edit : formatter.toFileHeader(entry).toEditList()) {
          for (int line = edit.getBeginB() + 1; line <= edit.getEndB(); line++) {
            lines.add(line);
          }
          if (edit.getType() == Edit.Type.DELETE) {
            // No line is before the first; one past the last matches nothing.
            if (edit.getBeginB() > 0) {
              beside.add(edit.getBeginB());
            }
            beside.add(edit.getBeginB() + 1);
          }
        }
        if (!lines.isEmpty()) {
          changed.put(entry.getNewPath(), lines);
        }
        if (!beside.isEmpty()) {
          besideDeletions.put(entry.getNewPath(), beside);
        }
      }
    }
    return new Result(base.name(), repository.getWorkTree(), changed, besideDeletions);
  }

  // Pairs the deleted and added files by content, reading the new side from the working tree.
  private static List<DiffEntry> detectRenames(
      Repository repository, ObjectReader reader, List<DiffEntry> entries) throws IOException {
    RenameDetector renames = new RenameDetector(repository);
    renames.setRenameLimit(
        repository.getConfig().getInt("diff", null, "renameLimit", RENAME_LIMIT));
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
