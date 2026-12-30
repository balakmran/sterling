package dev.balakmran.sterling.internal;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.jspecify.annotations.Nullable;

/**
 * Walks the work tree, taking the ID of a file that git's index shows as unchanged from the index.
 *
 * <p>A plain {@link FileTreeIterator} reads and hashes every file it's asked about, so a comparison
 * reads every source in the repository. Like {@code git status}, this one reads only the files
 * whose size or times aren't the ones the index recorded, and those changed too close to when the
 * index was written for their times to tell. The times include when the file's metadata last
 * changed, where the system keeps it (not on Windows): a tool that puts back a modification time
 * can't put that one back. An entry marked {@code --assume-unchanged} is read as well, since that
 * flag hides edits from git, not from a gate.
 */
final class IndexedTreeIterator extends FileTreeIterator {
  private final DirCache index;

  /**
   * Starts at the work tree's root.
   *
   * @param repository the repository
   */
  IndexedTreeIterator(Repository repository) {
    super(repository);
    this.index = index(repository);
  }

  private IndexedTreeIterator(IndexedTreeIterator parent, File directory) {
    super(parent, directory, parent.fs, parent.fileModeStrategy);
    this.index = parent.index;
  }

  // JGit can't read a split or sparse index. An empty one only means every file is read.
  private static DirCache index(Repository repository) {
    try {
      return repository.readDirCache();
    } catch (IOException e) {
      return DirCache.newInCore();
    }
  }

  @Override
  protected AbstractTreeIterator enterSubtree() {
    return new IndexedTreeIterator(this, ((FileEntry) current()).getFile());
  }

  // JGit doesn't take a repository in the work tree for a directory, so "build/" wouldn't match it.
  @Override
  protected boolean isEntryIgnored(int length) throws IOException {
    int actual = mode;
    if (FileMode.GITLINK.equals(actual)) {
      mode = FileMode.TYPE_TREE;
    }
    try {
      return super.isEntryIgnored(length);
    } finally {
      mode = actual;
    }
  }

  // The ID starts at 0, which idOffset() already returns: only a DirCacheIterator changes that.
  @Override
  public byte[] idBuffer() {
    DirCacheEntry entry = unchanged();
    if (entry == null) {
      return super.idBuffer();
    }
    byte[] id = new byte[Constants.OBJECT_ID_LENGTH];
    entry.getObjectId().copyRawTo(id, 0);
    return id;
  }

  private @Nullable DirCacheEntry unchanged() {
    if ((mode & FileMode.TYPE_MASK) != FileMode.TYPE_FILE) {
      return null;
    }
    int position = index.findEntry(getEntryPathBuffer(), getEntryPathLength());
    if (position < 0) {
      return null;
    }
    DirCacheEntry entry = index.getEntry(position);
    return entry.getStage() == DirCacheEntry.STAGE_0
            && !entry.isAssumeValid()
            && compareMetadata(entry) == MetadataDiff.EQUAL
            && sameChangeTime(entry, ((FileEntry) current()).getFile().toPath())
        ? entry
        : null;
  }

  // JGit doesn't compare it, and records none in an index it writes: those files are read.
  private static boolean sameChangeTime(DirCacheEntry entry, Path file) {
    if (!file.getFileSystem().supportedFileAttributeViews().contains("unix")) {
      return true;
    }
    try {
      FileTime changed = (FileTime) Files.getAttribute(file, "unix:ctime", NOFOLLOW_LINKS);
      return changed.toMillis() == entry.getCreationTime();
    } catch (IOException e) {
      return false;
    }
  }
}
