package dev.balakmran.sterling.evals.score;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.BundleWriter;

/** Keeps a project's history in one file, so a scorecard can hold what the agent committed. */
public final class RepoBundle {
  private RepoBundle() {}

  /**
   * Writes a git bundle of every branch and tag of a repository.
   *
   * @param project the project directory, a git repository
   * @param bundle the file to write
   * @return true when a bundle was written; false when the project has no commits or isn't a
   *     repository
   * @throws IOException if the bundle can't be written
   */
  public static boolean write(Path project, Path bundle) throws IOException {
    if (!Files.isDirectory(project.resolve(".git"))) {
      return false;
    }
    try (Git git = Git.open(project.toFile())) {
      Repository repository = git.getRepository();
      BundleWriter writer = new BundleWriter(repository);
      boolean any = false;
      for (Ref ref : repository.getRefDatabase().getRefs()) {
        String name = ref.getName();
        if ((name.startsWith("refs/heads/") || name.startsWith("refs/tags/"))
            && ref.getObjectId() != null) {
          writer.include(name, ref.getObjectId());
          any = true;
        }
      }
      if (!any) {
        return false;
      }
      try (OutputStream out = Files.newOutputStream(bundle)) {
        writer.writeBundle(NullProgressMonitor.INSTANCE, out);
      }
      return true;
    }
  }
}
