package dev.balakmran.sterling.internal;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.eclipse.jgit.diff.ContentSource;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;

/**
 * The files of another source, each read from it once.
 *
 * <p>JGit's source for a working tree walks it from the root each time it opens a file, and its
 * rename detection opens every added file once for each deleted one. Moving 400 files took minutes.
 *
 * <p>Only so many bytes are kept. The files past that are read from the other source each time,
 * which is slower but gives the same content.
 */
final class RememberedContents extends ContentSource {
  private final ContentSource source;
  private final Map<String, Long> sizes = new HashMap<>();
  private final Map<String, ObjectLoader> contents = new HashMap<>();
  private long room;

  /**
   * Starts with nothing read.
   *
   * @param source where the files are read from
   * @param maxBytes how many bytes of content to keep in all
   */
  RememberedContents(ContentSource source, long maxBytes) {
    this.source = source;
    this.room = maxBytes;
  }

  @Override
  public long size(String path, ObjectId id) throws IOException {
    Long known = sizes.get(path);
    if (known != null) {
      return known;
    }
    long size = source.size(path, id);
    sizes.put(path, size);
    return size;
  }

  @Override
  public ObjectLoader open(String path, ObjectId id) throws IOException {
    ObjectLoader known = contents.get(path);
    if (known != null) {
      return known;
    }
    ObjectLoader loader = source.open(path, id);
    if (loader.getSize() > room) {
      return loader;
    }
    byte[] bytes = loader.getCachedBytes(Integer.MAX_VALUE);
    room -= bytes.length;
    ObjectLoader kept = new ObjectLoader.SmallObject(Constants.OBJ_BLOB, bytes);
    contents.put(path, kept);
    return kept;
  }

  @Override
  public boolean isWorkingTreeSource() {
    return source.isWorkingTreeSource();
  }

  @Override
  public void close() {
    source.close();
  }
}
