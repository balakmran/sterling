package dev.balakmran.sterling.evals.grade.world;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.eclipse.jgit.lib.ObjectId;

/** The files that configure a Gradle build: what the verify scripts called {@code build_files}. */
final class BuildFiles {
  /** The pathspecs that name them, for {@code git diff}. */
  static final String[] PATHSPECS = {"*.gradle.kts", "*.gradle", "*.properties", "*.toml"};

  private BuildFiles() {}

  /** The tracked build files, the wrapper's excepted, as paths relative to the project. */
  static List<String> tracked(History history) throws IOException {
    ObjectId head = history.head();
    return history.files(head).stream()
        .filter(file -> Pathspecs.matches(file, PATHSPECS))
        .filter(file -> !file.startsWith("gradle/wrapper/"))
        .toList();
  }

  /** Their texts, in the working tree, one after the other. */
  static String text(Path project, List<String> files) throws IOException {
    StringBuilder text = new StringBuilder();
    for (String file : files) {
      text.append(Texts.read(project.resolve(file))).append('\n');
    }
    return text.toString();
  }
}
