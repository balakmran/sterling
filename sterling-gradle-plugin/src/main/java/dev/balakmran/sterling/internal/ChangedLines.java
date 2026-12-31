package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.jgit.api.errors.CanceledException;
import org.eclipse.jgit.diff.ContentSource;
import org.eclipse.jgit.diff.DiffAlgorithm;
import org.eclipse.jgit.diff.DiffAlgorithm.SupportedAlgorithm;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.EditList;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.diff.RenameDetector;
import org.eclipse.jgit.errors.AmbiguousObjectException;
import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.errors.RepositoryNotFoundException;
import org.eclipse.jgit.errors.RevisionSyntaxException;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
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
 * <p>Lines are numbered as the file's compiler numbers them, which {@link SourceLines} explains. A
 * file that git would take for binary is compared like any other, but one over 50 MB is left out.
 *
 * <p>A submodule's files are compared with the commit it was at in the merge base. All their lines
 * are changed when there's no such commit: the submodule is new, or its clone is too shallow.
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
   * @param cuts the line just after each deletion that may have cut into a declaration, by file as
   *     in {@code lines}: one that didn't remove whole members, statements or comments
   */
  record Result(
      String mergeBase,
      File workTree,
      Map<String, SortedSet<Integer>> lines,
      Map<String, SortedSet<Integer>> besideDeletions,
      Map<String, SortedSet<Integer>> cuts) {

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
     * Whether a declaration changed: one of its lines did, or one was deleted from it. A whole
     * member deleted above or below it doesn't count.
     *
     * @param path the file's path relative to the work tree
     * @param declaration the declaration's lines
     * @return true when the change touched it
     */
    boolean touches(String path, DeclarationLines declaration) {
      return within(lines, path, declaration.first(), declaration.last())
          || within(cuts, path, declaration.first(), declaration.last());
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

  /**
   * What to compare.
   *
   * @param setting the setting that names the reference
   * @param suffixes the suffixes of the files to compare
   * @param sources the files and directories the caller asks about, with links resolved
   */
  private record Scope(String setting, List<String> suffixes, List<Path> sources) {
    boolean asksAbout(Path directory) {
      Path real = RepositoryPaths.real(directory);
      return sources.stream()
          .anyMatch(source -> source.startsWith(real) || real.startsWith(source));
    }
  }

  // Git's own default; JGit's is 400. Its memory use grows with the square of the files moved.
  private static final int RENAME_LIMIT = 1000;

  // Git's core.bigFileThreshold. Comparing a larger file could use up the daemon's memory.
  private static final long MAX_BYTES = 50L * 1024 * 1024;

  // Room for a thousand sources of 50 KB, at most this much of the daemon's memory.
  private static final long MAX_REMEMBERED_BYTES = 50L * 1024 * 1024;

  // JGit skips .gitattributes' eol, so a CRLF checkout would be all new; trailing blanks too.
  private static final RawTextComparator IGNORE_TRAILING = RawTextComparator.WS_IGNORE_TRAILING;

  // One with a quote after it may be inside a string, such as a URL.
  private static final Pattern LINE_COMMENT = Pattern.compile("//[^\"]*$");

  // Resolved here: JGit takes HEAD when the branch tracks nothing or a local branch.
  private static final Pattern UPSTREAM =
      Pattern.compile("(.*)@\\{(?:u|upstream)}(.*)", Pattern.CASE_INSENSITIVE);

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
   * Finds the lines changed since a reference.
   *
   * @param projectDir a directory in the git work tree, usually the project's
   * @param ref the reference: a branch, tag, remote-tracking branch or commit
   * @param setting the setting that names it, for the error messages, such as {@code
   *     sterling.coverage.newCodeFrom}
   * @param suffixes the suffixes of the files to compare; others are never hashed or diffed
   * @param sources the files and directories the caller asks about. A repository inside the work
   *     tree is read only when it has some of them, so an unrelated clone can't fail or slow this
   * @return the merge base, the work tree and the changed lines
   * @throws GradleException if the directory isn't in a git work tree, the reference isn't found, a
   *     shallow clone has no merge base with it, a repository with sources can't be opened, or the
   *     repository uses SHA-256
   */
  static Result since(
      File projectDir,
      String ref,
      String setting,
      List<String> suffixes,
      Collection<File> sources) {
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
      Map<String, SortedSet<Integer>> changed = new TreeMap<>();
      Map<String, SortedSet<Integer>> besideDeletions = new TreeMap<>();
      Map<String, SortedSet<Integer>> cuts = new TreeMap<>();
      List<Path> asked =
          sources.stream().map(source -> RepositoryPaths.real(source.toPath())).toList();
      Scope scope = new Scope(setting, suffixes, asked);
      diff(repository, base, scope, "", changed, besideDeletions, cuts);
      return new Result(base.name(), repository.getWorkTree(), changed, besideDeletions, cuts);
    } catch (MissingObjectException e) {
      throw new GradleException(
          setting
              + " is "
              + ref
              + ", but the clone of "
              + projectDir
              + " lacks a file or commit to compare with, as a partial clone does. Run `git diff"
              + " --merge-base "
              + ref
              + "` first, which fetches what it lacks, or clone without `--filter`."
              + WHOLE_PROJECT,
          e);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read the git repository of " + projectDir, e);
    }
  }

  // Null when git doesn't know the reference, or it's ambiguous, malformed or names no commit.
  private static @Nullable ObjectId resolve(Repository repository, String ref) throws IOException {
    Matcher upstream = UPSTREAM.matcher(ref);
    String known = ref;
    if (upstream.matches()) {
      String tracked = upstream(repository, group(upstream, 1));
      if (tracked == null) {
        return null;
      }
      known = tracked + group(upstream, 2);
    }
    try {
      return repository.resolve(known + "^{commit}");
    } catch (AmbiguousObjectException | IncorrectObjectTypeException | RevisionSyntaxException e) {
      return null;
    }
  }

  // The full name of the reference a branch tracks, or null when it tracks none.
  private static @Nullable String upstream(Repository repository, String branch)
      throws IOException {
    String name = branch;
    if (branch.isEmpty() || branch.equals("@") || branch.equals(Constants.HEAD)) {
      String head = repository.getFullBranch();
      if (head == null || !head.startsWith(Constants.R_HEADS)) {
        return null;
      }
      name = head;
    }
    return new BranchConfig(repository.getConfig(), Repository.shortenRefName(name))
        .getTrackingBranch();
  }

  private static String group(Matcher matcher, int group) {
    String text = matcher.group(group);
    return text == null ? "" : text;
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
    return requireSha1(repository, projectDir, setting);
  }

  // JGit opens one with SHA-256 names, then fails on its commits or its index.
  private static Repository requireSha1(Repository repository, File directory, String setting) {
    if ("sha256"
        .equalsIgnoreCase(repository.getConfig().getString("extensions", null, "objectFormat"))) {
      repository.close();
      throw new GradleException(
          setting
              + " can't be used in "
              + directory
              + ", whose git repository uses SHA-256 object names. Sterling reads only SHA-1 ones."
              + WHOLE_PROJECT);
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

  // Adds one repository's changed lines, and those of the ones inside it, whose paths get a prefix.
  private static void diff(
      Repository repository,
      @Nullable RevCommit base,
      Scope scope,
      String prefix,
      Map<String, SortedSet<Integer>> changed,
      Map<String, SortedSet<Integer>> besideDeletions,
      Map<String, SortedSet<Integer>> cuts)
      throws IOException {
    NestedRepositories nested = new NestedRepositories();
    try (ObjectReader reader = repository.newObjectReader();
        DiffFormatter formatter = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
      formatter.setRepository(repository);
      // The formatter's own detector reads blobs only, and an uncommitted file has none.
      formatter.setDetectRenames(false);
      List<TreeFilter> filters = new ArrayList<>();
      filters.add(nested);
      scope.suffixes().forEach(suffix -> filters.add(PathSuffixFilter.create(suffix)));
      formatter.setPathFilter(OrTreeFilter.create(filters));
      AbstractTreeIterator before =
          base == null
              ? new EmptyTreeIterator()
              : new CanonicalTreeParser(null, reader, base.getTree());
      List<DiffEntry> entries = formatter.scan(before, new IndexedTreeIterator(repository));
      ContentSource.Pair contents =
          new ContentSource.Pair(
              ContentSource.create(reader),
              new RememberedContents(
                  ContentSource.create(new FileTreeIterator(repository)), MAX_REMEMBERED_BYTES));
      DiffAlgorithm algorithm =
          DiffAlgorithm.getAlgorithm(
              repository
                  .getConfig()
                  .getEnum(
                      ConfigConstants.CONFIG_DIFF_SECTION,
                      null,
                      ConfigConstants.CONFIG_KEY_ALGORITHM,
                      SupportedAlgorithm.HISTOGRAM));
      for (DiffEntry entry : detectRenames(repository, contents, entries)) {
        if (entry.getChangeType() == DiffEntry.ChangeType.DELETE) {
          continue;
        }
        if (size(contents, DiffEntry.Side.OLD, entry) > MAX_BYTES
            || size(contents, DiffEntry.Side.NEW, entry) > MAX_BYTES) {
          continue;
        }
        // Not the formatter's own comparison, which finds no lines in a file that looks binary.
        SourceLines source = newSide(repository, contents, entry);
        RawText old = side(contents, DiffEntry.Side.OLD, entry).text();
        EditList edits = algorithm.diff(IGNORE_TRAILING, old, source.text());
        SortedSet<Integer> lines = new TreeSet<>();
        SortedSet<Integer> beside = new TreeSet<>();
        SortedSet<Integer> cut = new TreeSet<>();
        for (Edit edit : edits) {
          for (int index = edit.getBeginB(); index < edit.getEndB(); index++) {
            lines.add(source.number(index));
          }
          if (edit.getType() == Edit.Type.DELETE) {
            // No line is before the first; one past the last matches nothing.
            if (edit.getBeginB() > 0) {
              beside.add(source.number(edit.getBeginB() - 1));
            }
            beside.add(source.number(edit.getBeginB()));
            if (!removesWhole(old, edit)) {
              cut.add(source.number(edit.getBeginB()));
            }
          }
        }
        if (!lines.isEmpty()) {
          changed.put(prefix + entry.getNewPath(), lines);
        }
        if (!beside.isEmpty()) {
          besideDeletions.put(prefix + entry.getNewPath(), beside);
        }
        if (!cut.isEmpty()) {
          cuts.put(prefix + entry.getNewPath(), cut);
        }
      }
    }
    for (var entry : nested.commits().entrySet()) {
      String path = entry.getKey();
      File directory = new File(repository.getWorkTree(), path);
      if (!scope.asksAbout(directory.toPath())) {
        continue;
      }
      try (Repository inner = openNested(directory, scope.setting());
          RevWalk walk = new RevWalk(inner)) {
        ObjectId commit = entry.getValue();
        RevCommit then = inner.getObjectDatabase().has(commit) ? walk.parseCommit(commit) : null;
        diff(inner, then, scope, prefix + path + "/", changed, besideDeletions, cuts);
      }
    }
  }

  // Whether a deletion took whole members, statements or comments. A diff can place one between
  // equal lines, such as two fields' annotations, in several ways: one that does is enough.
  private static boolean removesWhole(RawText old, Edit edit) {
    int begin = edit.getBeginA();
    int end = edit.getEndA();
    while (begin > 0 && IGNORE_TRAILING.equals(old, begin - 1, old, end - 1)) {
      begin--;
      end--;
    }
    while (!endsWhole(old, begin, end)) {
      if (end >= old.size() || !IGNORE_TRAILING.equals(old, begin, old, end)) {
        return false;
      }
      begin++;
      end++;
    }
    return true;
  }

  private static boolean endsWhole(RawText text, int begin, int end) {
    for (int i = end - 1; i >= begin; i--) {
      String line = LINE_COMMENT.matcher(text.getString(i)).replaceFirst("").strip();
      if (!line.isEmpty()) {
        return line.endsWith(";") || line.endsWith("}") || line.endsWith("*/");
      }
    }
    return true;
  }

  private static Repository openNested(File directory, String setting) throws IOException {
    try {
      return requireSha1(
          new FileRepositoryBuilder().setWorkTree(directory).setMustExist(true).build(),
          directory,
          setting);
    } catch (RepositoryNotFoundException e) {
      throw new GradleException(
          setting
              + " is set, and this project has sources in "
              + directory
              + ", a git repository that can't be opened. Repair it (`git submodule update --init`"
              + " for a submodule, `git worktree repair` for a linked worktree)."
              + WHOLE_PROJECT,
          e);
    }
  }

  private static long size(ContentSource.Pair contents, DiffEntry.Side side, DiffEntry entry)
      throws IOException {
    return entry.getMode(side).getObjectType() == Constants.OBJ_BLOB
        ? contents.open(side, entry).getSize()
        : 0;
  }

  // The working tree's side. Git's autocrlf hides carriage returns that the compiler counts, so
  // the numbers come from the file itself.
  private static SourceLines newSide(
      Repository repository, ContentSource.Pair contents, DiffEntry entry) throws IOException {
    SourceLines lines = side(contents, DiffEntry.Side.NEW, entry);
    FileMode mode = entry.getNewMode();
    if (!FileMode.REGULAR_FILE.equals(mode) && !FileMode.EXECUTABLE_FILE.equals(mode)) {
      return lines;
    }
    Path file = repository.getWorkTree().toPath().resolve(entry.getNewPath());
    return lines.numberedAs(SourceLines.of(entry.getNewPath(), Files.readAllBytes(file)));
  }

  // No lines for a side that has no file: an added one's old side, or a submodule's.
  private static SourceLines side(ContentSource.Pair contents, DiffEntry.Side side, DiffEntry entry)
      throws IOException {
    byte[] content =
        entry.getMode(side).getObjectType() == Constants.OBJ_BLOB
            ? contents.open(side, entry).getCachedBytes(Integer.MAX_VALUE)
            : new byte[0];
    return SourceLines.of(entry.getNewPath(), content);
  }

  // Pairs the deleted and added files by content, reading the new side from the working tree.
  private static List<DiffEntry> detectRenames(
      Repository repository, ContentSource.Pair contents, List<DiffEntry> entries)
      throws IOException {
    RenameDetector renames = new RenameDetector(repository);
    renames.setRenameLimit(
        repository.getConfig().getInt("diff", null, "renameLimit", RENAME_LIMIT));
    renames.addAll(entries);
    try {
      return renames.compute(contents, NullProgressMonitor.INSTANCE);
    } catch (CanceledException e) {
      // NullProgressMonitor never cancels.
      throw new IllegalStateException(e);
    }
  }
}
