package dev.balakmran.sterling.internal;

import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.WorkingTreeIterator;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

/**
 * Notes the repositories inside a work tree, such as submodules, while something else walks it.
 *
 * <p>Git compares only which commit a submodule is at, never the files in it. This filter leaves
 * every path to the filters after it, and only remembers where the other repositories are, so that
 * finding them takes no walk of its own. The walk compares a commit with the work tree, in that
 * order.
 */
final class NestedRepositories extends TreeFilter implements Cloneable {
  private static final int COMMIT = 0;
  private static final int WORK_TREE = 1;

  private final Map<String, ObjectId> commits = new TreeMap<>();

  /**
   * The repositories the walk met, except ignored ones that the commit doesn't have.
   *
   * @return the commit each was at, by its path in the work tree; the zero ID when it's new
   */
  Map<String, ObjectId> commits() {
    return commits;
  }

  @Override
  public boolean include(TreeWalk walker) throws IOException {
    if (FileMode.GITLINK.equals(walker.getRawMode(WORK_TREE))) {
      boolean known = FileMode.GITLINK.equals(walker.getRawMode(COMMIT));
      if (known || !ignored(walker)) {
        commits.put(walker.getPathString(), known ? walker.getObjectId(COMMIT) : ObjectId.zeroId());
      }
    }
    return false;
  }

  private static boolean ignored(TreeWalk walker) throws IOException {
    return walker.getTree(WORK_TREE, WorkingTreeIterator.class).isEntryIgnored();
  }

  @Override
  public boolean shouldBeRecursive() {
    return true;
  }

  // JGit's filters all have one. This one's copies must fill the same map.
  @Override
  public TreeFilter clone() {
    return this;
  }
}
