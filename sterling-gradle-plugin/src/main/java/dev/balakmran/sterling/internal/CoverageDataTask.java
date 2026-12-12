package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/**
 * The {@code stlCovTestedBy} task: copies the JaCoCo execution data of the modules named in {@code
 * sterlingTestedBy} into this one.
 *
 * <p>The copy is what lets {@code jacocoTestReport} run after the other modules' tests without
 * depending on them, so running this module's {@code test} alone never runs theirs. Data from a
 * module no longer named is deleted.
 *
 * <p>JaCoCo skips its report and its verification when there is no execution data, so code without
 * tests would pass. While the build includes the tests, this task adds an empty data file: JaCoCo
 * then runs, nothing is covered, and the thresholds decide. When the build leaves out the tests of
 * this module or of one it names, there is no such file, and JaCoCo's condition applies.
 */
@DisableCachingByDefault(because = "It only copies files.")
public abstract class CoverageDataTask extends DefaultTask {
  // Zero bytes is valid execution data: JaCoCo reads it as no session and no class.
  private static final String EMPTY = "empty.exec";

  /** Creates the task. Sterling registers it as {@code stlCovTestedBy}; Gradle instantiates it. */
  public CoverageDataTask() {}

  /**
   * The other modules' execution data, and every module's {@link CoverageTestsTask} marker,
   * including this one's. A test task that ran no test writes no data, so files can be missing.
   *
   * @return the execution data files
   */
  @InputFiles
  @PathSensitive(PathSensitivity.NONE)
  public abstract ConfigurableFileCollection getExecutionData();

  /**
   * The dependencies in {@code sterlingTestedBy} that publish no coverage data, which fail the
   * task.
   *
   * @return the dependencies, as Gradle names them
   */
  @Input
  public abstract ListProperty<String> getWithoutSterling();

  /**
   * Where the data is copied, with one directory per file, since each module has a {@code
   * test.exec}.
   *
   * @return the directory
   */
  @OutputDirectory
  public abstract DirectoryProperty getDestination();

  /**
   * Gradle's file operations.
   *
   * @return the file operations
   */
  @Inject
  protected abstract FileSystemOperations getFiles();

  /** Copies the data. */
  @TaskAction
  public void copy() {
    List<String> without = getWithoutSterling().get();
    if (!without.isEmpty()) {
      throw new GradleException(noDataMessage(without));
    }
    List<File> data = new ArrayList<>();
    boolean testsInBuild = true;
    for (File file : getExecutionData().getFiles()) {
      if (file.getName().equals(CoverageTestsTask.MARKER)) {
        testsInBuild &= CoverageTestsTask.read(file);
      } else {
        data.add(file);
      }
    }
    getFiles()
        .sync(sync -> {
          sync.into(getDestination());
          for (int i = 0; i < data.size(); i++) {
            String directory = String.valueOf(i);
            sync.from(data.get(i), file -> file.into(directory));
          }
        });
    if (testsInBuild) {
      Path empty = getDestination().file(EMPTY).get().getAsFile().toPath();
      try {
        Files.createFile(empty);
      } catch (IOException e) {
        throw FileErrors.of("Couldn't write " + empty, e);
      }
    }
  }

  /**
   * Why modules named by {@code sterlingTestedBy} can't share their coverage, and what to do.
   *
   * @param without the paths of the modules without Sterling
   * @return the message, ending with its troubleshooting link
   */
  public static String noDataMessage(List<String> without) {
    return Troubleshooting.TESTED_BY.after(
        "sterlingTestedBy names "
            + String.join(", ", without)
            + (without.size() == 1 ? ", which has" : ", which have")
            + " no coverage data to share. Apply the java and dev.balakmran.sterling"
            + " plugins there.");
  }
}
