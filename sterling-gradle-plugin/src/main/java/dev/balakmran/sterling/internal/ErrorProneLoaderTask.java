package dev.balakmran.sterling.internal;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/**
 * The {@code stlErrorProneLoader} task: writes the jar that keeps Error Prone loaded between
 * compilations.
 *
 * <p>The jar is a resource of Sterling's own, holding one javac plugin. It has to be a file of its
 * own because javac loads it from the annotation processor path. It has no inputs: Gradle runs the
 * task again when the plugin that contains the jar changes.
 */
@DisableCachingByDefault(because = "Copies one small file")
public abstract class ErrorProneLoaderTask extends DefaultTask {
  /** The resource the jar is packed as. */
  static final String RESOURCE = "/dev/balakmran/sterling/errorprone-loader.jar";

  /**
   * Creates the task. Sterling registers it as {@code stlErrorProneLoader}; Gradle instantiates it.
   */
  public ErrorProneLoaderTask() {}

  /**
   * Where the jar is written.
   *
   * @return the jar
   */
  @OutputFile
  public abstract RegularFileProperty getJar();

  /** Writes the jar. */
  @TaskAction
  public void write() {
    Path jar = getJar().get().getAsFile().toPath();
    try (InputStream resource = ErrorProneLoaderTask.class.getResourceAsStream(RESOURCE)) {
      if (resource == null) {
        throw new FileNotFoundException(RESOURCE);
      }
      Files.copy(resource, jar, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't write " + jar, e);
    }
  }
}
