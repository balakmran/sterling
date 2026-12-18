package dev.balakmran.sterling.evals.grade.world;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffEntry.ChangeType;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.jspecify.annotations.Nullable;

/**
 * What the graders ask of a project's git repository, in the words of the git commands the verify
 * scripts used: {@code git log initial..HEAD}, {@code git diff --name-only}, {@code git status}.
 */
final class History implements AutoCloseable {
  /** Added, modified and deleted files: {@code git diff} without a filter. */
  static final Set<ChangeType> ANY = EnumSet.allOf(ChangeType.class);

  /** {@code --diff-filter=A}. */
  static final Set<ChangeType> ADDED = EnumSet.of(ChangeType.ADD);

  /** {@code --diff-filter=AM}. */
  static final Set<ChangeType> ADDED_OR_MODIFIED = EnumSet.of(ChangeType.ADD, ChangeType.MODIFY);

  /** {@code --diff-filter=MD}. */
  static final Set<ChangeType> MODIFIED_OR_DELETED =
      EnumSet.of(ChangeType.MODIFY, ChangeType.DELETE);

  /** {@code --diff-filter=D}. */
  static final Set<ChangeType> DELETED = EnumSet.of(ChangeType.DELETE);

  private final Git git;
  private final Repository repository;

  private History(Git git) {
    this.git = git;
    this.repository = git.getRepository();
  }

  /**
   * Opens the repository of a project.
   *
   * @param project the project directory
   * @return its history
   * @throws IOException if there is no repository
   */
  static History open(Path project) throws IOException {
    return new History(Git.open(project.toFile()));
  }

  @Override
  public void close() {
    git.close();
  }

  /** The commit the fixture started from: the oldest root commit reachable from HEAD. */
  RevCommit initial() throws IOException {
    try (RevWalk walk = new RevWalk(repository)) {
      walk.markStart(walk.parseCommit(head()));
      @Nullable RevCommit root = null;
      for (RevCommit commit : walk) {
        if (commit.getParentCount() == 0) {
          root = commit;
        }
      }
      if (root == null) {
        throw new IOException("The project has no commits.");
      }
      return root;
    }
  }

  /** What a ref points at, such as {@code HEAD}, {@code main} or the {@code eval-start} tag. */
  @Nullable ObjectId resolve(String name) throws IOException {
    return repository.resolve(name + "^{commit}");
  }

  ObjectId head() throws IOException {
    @Nullable ObjectId head = repository.resolve(Constants.HEAD);
    if (head == null) {
      throw new IOException("The project has no commits.");
    }
    return head;
  }

  /** {@code git rev-list --reverse base..HEAD}: the commits after {@code base}, oldest first. */
  List<RevCommit> since(ObjectId base) throws IOException {
    try (RevWalk walk = new RevWalk(repository)) {
      walk.sort(RevSort.TOPO);
      walk.sort(RevSort.REVERSE, true);
      walk.markStart(walk.parseCommit(head()));
      walk.markUninteresting(walk.parseCommit(base));
      List<RevCommit> commits = new ArrayList<>();
      for (RevCommit commit : walk) {
        commits.add(commit);
      }
      return commits;
    }
  }

  /** The subjects of {@link #since}, oldest first. */
  List<String> subjects(ObjectId base) throws IOException {
    return since(base).stream().map(RevCommit::getShortMessage).toList();
  }

  /** How many commits HEAD has behind it, itself included. */
  int count() throws IOException {
    try (RevWalk walk = new RevWalk(repository)) {
      walk.markStart(walk.parseCommit(head()));
      int count = 0;
      for (RevCommit ignored : walk) {
        count++;
      }
      return count;
    }
  }

  /** A commit's message after its subject and the blank line below it, as {@code %b} prints. */
  static String body(RevCommit commit) {
    String message = commit.getFullMessage();
    int firstLine = message.indexOf('\n');
    return firstLine < 0 ? "" : message.substring(firstLine + 1).strip();
  }

  /** Local branch names without {@code refs/heads/}. */
  List<String> branches() throws IOException {
    try {
      return git.branchList().call().stream()
          .map(org.eclipse.jgit.lib.Ref::getName)
          .filter(name -> name.startsWith(Constants.R_HEADS))
          .map(name -> name.substring(Constants.R_HEADS.length()))
          .toList();
    } catch (GitAPIException e) {
      throw new IOException("git branch failed: " + e.getMessage(), e);
    }
  }

  /** {@code git branch --show-current}: the branch's name, empty when HEAD is detached. */
  String branch() throws IOException {
    @Nullable String full = repository.getFullBranch();
    return full != null && full.startsWith(Constants.R_HEADS)
        ? full.substring(Constants.R_HEADS.length())
        : "";
  }

  /** {@code git remote}: the names of the remotes. */
  Set<String> remotes() {
    return repository.getConfig().getSubsections("remote");
  }

  /** {@code git status --porcelain} for every path, untracked ones included. */
  List<String> uncommitted() throws IOException {
    try {
      org.eclipse.jgit.api.Status status = git.status().call();
      Set<String> paths = new java.util.TreeSet<>();
      paths.addAll(status.getAdded());
      paths.addAll(status.getChanged());
      paths.addAll(status.getModified());
      paths.addAll(status.getRemoved());
      paths.addAll(status.getMissing());
      paths.addAll(status.getConflicting());
      paths.addAll(status.getUntracked());
      return List.copyOf(paths);
    } catch (GitAPIException e) {
      throw new IOException("git status failed: " + e.getMessage(), e);
    }
  }

  /**
   * {@code git diff --name-only [--diff-filter] from to -- pathspecs}.
   *
   * @param pathspecs directories (a path prefix) and {@code *.ext} globs; none for every path
   */
  List<String> changed(ObjectId from, ObjectId to, Set<ChangeType> filter, String... pathspecs)
      throws IOException {
    List<String> names = new ArrayList<>();
    try (DiffFormatter formatter = formatter(0)) {
      for (DiffEntry entry : formatter.scan(from, to)) {
        String path = path(entry);
        if (filter.contains(entry.getChangeType()) && Pathspecs.matches(path, pathspecs)) {
          names.add(path);
        }
      }
    }
    return names;
  }

  /** The files a commit changed from its first parent, as {@code git diff-tree -r} lists them. */
  List<String> changedBy(RevCommit commit) throws IOException {
    if (commit.getParentCount() == 0) {
      return List.of();
    }
    return changed(commit.getParent(0), commit, ANY);
  }

  /** {@code git diff -U<context> from to -- pathspecs}, as text. */
  String diff(ObjectId from, ObjectId to, int context, String... pathspecs) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (DiffFormatter formatter = new DiffFormatter(out)) {
      formatter.setRepository(repository);
      formatter.setContext(context);
      List<DiffEntry> entries = new ArrayList<>();
      for (DiffEntry entry : formatter.scan(from, to)) {
        if (Pathspecs.matches(path(entry), pathspecs)) {
          entries.add(entry);
        }
      }
      formatter.format(entries);
    }
    return out.toString(StandardCharsets.UTF_8);
  }

  /** {@code git diff --numstat}: lines added and deleted in one file; zeros when it's the same. */
  int[] numstat(ObjectId from, ObjectId to, String path) throws IOException {
    int added = 0;
    int deleted = 0;
    try (DiffFormatter formatter = formatter(0)) {
      for (DiffEntry entry : formatter.scan(from, to)) {
        if (path(entry).equals(path)) {
          for (Edit edit : formatter.toFileHeader(entry).toEditList()) {
            added += edit.getEndB() - edit.getBeginB();
            deleted += edit.getEndA() - edit.getBeginA();
          }
        }
      }
    }
    return new int[] {added, deleted};
  }

  /** A file as a commit has it, or null when the commit doesn't. */
  @Nullable String read(ObjectId commit, String path) throws IOException {
    byte @Nullable [] bytes = readBytes(commit, path);
    return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
  }

  /** Exact bytes of a file at a commit, or null when the commit doesn't have it. */
  byte @Nullable [] readBytes(ObjectId commit, String path) throws IOException {
    try (RevWalk walk = new RevWalk(repository);
        TreeWalk tree = TreeWalk.forPath(repository, path, walk.parseCommit(commit).getTree())) {
      if (tree == null) {
        return null;
      }
      return repository.open(tree.getObjectId(0)).getBytes();
    }
  }

  /** {@code git ls-tree -r --name-only}: every file a commit has. */
  List<String> files(ObjectId commit) throws IOException {
    List<String> files = new ArrayList<>();
    try (RevWalk walk = new RevWalk(repository);
        TreeWalk tree = new TreeWalk(repository)) {
      tree.addTree(walk.parseCommit(commit).getTree());
      tree.setRecursive(true);
      while (tree.next()) {
        files.add(tree.getPathString());
      }
    }
    return files;
  }

  /** {@code git checkout}: the working tree at a commit, or at a branch. */
  void checkout(String name) throws IOException {
    try {
      git.checkout().setName(name).call();
    } catch (GitAPIException e) {
      throw new IOException("git checkout " + name + " failed: " + e.getMessage(), e);
    }
  }

  /** {@code git checkout -- .}: drops the changes to tracked files. */
  void discardChanges() throws IOException {
    try {
      git.checkout().setAllPaths(true).call();
    } catch (GitAPIException e) {
      throw new IOException("git checkout -- . failed: " + e.getMessage(), e);
    }
  }

  /**
   * The id of the tree {@code git add -A} would write for the working tree: what a commit of
   * everything would hold.
   */
  ObjectId treeOfWorkingTree() throws IOException {
    try {
      git.add().addFilepattern(".").call();
      git.add().setUpdate(true).addFilepattern(".").call();
      DirCache index = repository.readDirCache();
      try (ObjectInserter inserter = repository.newObjectInserter()) {
        ObjectId tree = index.writeTree(inserter);
        inserter.flush();
        return tree;
      }
    } catch (GitAPIException e) {
      throw new IOException("git add failed: " + e.getMessage(), e);
    }
  }

  /** The tree a commit holds. */
  ObjectId treeOf(ObjectId commit) throws IOException {
    try (RevWalk walk = new RevWalk(repository)) {
      return walk.parseCommit(commit).getTree().getId();
    }
  }

  /** The abbreviated name of a commit, as {@code git rev-parse --short} prints it. */
  String shortName(ObjectId commit) {
    return commit.abbreviate(7).name();
  }

  private DiffFormatter formatter(int context) {
    DiffFormatter formatter = new DiffFormatter(java.io.OutputStream.nullOutputStream());
    formatter.setRepository(repository);
    formatter.setContext(context);
    return formatter;
  }

  private static String path(DiffEntry entry) {
    return entry.getChangeType() == ChangeType.DELETE ? entry.getOldPath() : entry.getNewPath();
  }
}
