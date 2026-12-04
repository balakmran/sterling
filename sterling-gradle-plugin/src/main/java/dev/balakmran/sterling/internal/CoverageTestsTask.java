package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/**
 * The {@code stlCovTests} task: writes whether the build includes the module's counted tests, or
 * leaves them out, as {@code -x test} does.
 *
 * <p>A missing execution data file can't tell the two apart, because a suite without tests writes
 * none either. Only the module itself may ask which of its tasks are in the build, so it publishes
 * the answer with its execution data.
 */
@DisableCachingByDefault(because = "It only writes a marker file.")
public abstract class CoverageTestsTask extends DefaultTask {
  /** The marker's file name, so {@link CoverageDataTask} can tell it from execution data. */
  public static final String MARKER = "sterling-tests-in-build";

  /** Creates the task. Sterling registers it as {@code stlCovTests}; Gradle instantiates it. */
  public CoverageTestsTask() {}

  /**
   * Whether a counted test task is in the build.
   *
   * @return whether the tests are in the build
   */
  @Input
  public abstract Property<Boolean> getInBuild();

  /**
   * The marker file, named {@value #MARKER}. It holds {@code true} or {@code false}: Gradle's
   * up-to-date check doesn't tell a missing input file from one that isn't an input.
   *
   * @return the marker file
   */
  @OutputFile
  public abstract RegularFileProperty getMarker();

  /**
   * Reads a marker this task wrote.
   *
   * @param marker the marker file
   * @return whether the tests are in the build
   */
  static boolean read(File marker) {
    try {
      return Boolean.parseBoolean(Files.readString(marker.toPath()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Writes the marker. */
  @TaskAction
  public void mark() {
    File marker = getMarker().get().getAsFile();
    try {
      Files.writeString(marker.toPath(), String.valueOf(getInBuild().get()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
