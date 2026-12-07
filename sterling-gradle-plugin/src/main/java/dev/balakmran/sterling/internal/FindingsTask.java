package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/**
 * Writes a module's findings file, {@code build/sterling/findings.json}, from what each tool's task
 * kept under {@code build/sterling/}.
 *
 * <p>It finalizes every task that finds something, so the file is written when the gate fails, with
 * or without {@code --continue}. A task that didn't run keeps its last run's findings.
 */
@DisableCachingByDefault(because = "Merging a few small files is faster than the cache")
public abstract class FindingsTask extends DefaultTask {
  /** The version of the findings file's schema. */
  public static final int SCHEMA_VERSION = 1;

  /** Creates the task. */
  public FindingsTask() {}

  /**
   * The project's path, such as {@code :core}.
   *
   * @return the path
   */
  @Input
  public abstract Property<String> getProjectPath();

  /**
   * Sterling's version, written into the file.
   *
   * @return the version
   */
  @Input
  public abstract Property<String> getSterlingVersion();

  /**
   * Where the compile tasks keep their findings, {@code build/sterling/compile/}, with one
   * directory per task.
   *
   * @return the directory, which may not exist
   */
  @InputFiles
  @PathSensitive(PathSensitivity.RELATIVE)
  public abstract ConfigurableFileCollection getCompileFindings();

  /**
   * Whether Error Prone runs: while it's off, the file holds none of its findings, nor NullAway's,
   * which runs inside it.
   *
   * @return the {@code errorProne.enabled} setting
   */
  @Input
  public abstract Property<Boolean> getErrorProneEnabled();

  /**
   * Whether NullAway runs: while it's off, the file holds none of its findings.
   *
   * @return true while NullAway and Error Prone are both on
   */
  @Input
  public abstract Property<Boolean> getNullAwayActive();

  /**
   * The findings file.
   *
   * @return the file
   */
  @OutputFile
  public abstract RegularFileProperty getOutput();

  /** Writes the file. */
  @TaskAction
  public void write() {
    List<FileFinding> findings = new ArrayList<>();
    for (File directory : getCompileFindings().getFiles()) {
      File[] compiles = directory.listFiles(File::isDirectory);
      if (compiles != null) {
        for (File compile : compiles) {
          findings.addAll(CompileFindings.current(compile.toPath()));
        }
      }
    }
    // A compile that didn't run since the tool was turned off still holds its findings.
    boolean errorProne = getErrorProneEnabled().get();
    boolean nullAway = getNullAwayActive().get();
    findings.removeIf(finding ->
        (finding.tool().equals("ErrorProne") && !errorProne)
            || (finding.tool().equals("NullAway") && !nullAway));
    findings.sort(FileFinding.ORDER);
    write(getOutput().get().getAsFile().toPath(), findings);
  }

  private void write(Path file, List<FileFinding> findings) {
    Map<String, Object> header = new LinkedHashMap<>();
    header.put("schemaVersion", SCHEMA_VERSION);
    header.put("sterling", getSterlingVersion().get());
    header.put("project", getProjectPath().get());
    String json = Json.write(header);
    // One finding per line, so a reader that cuts long lines still sees each one.
    StringBuilder text = new StringBuilder(json.substring(0, json.length() - 1));
    text.append(",\"findings\":[");
    for (int i = 0; i < findings.size(); i++) {
      text.append(i == 0 ? "\n" : ",\n").append(Json.write(findings.get(i).toJson()));
    }
    text.append(findings.isEmpty() ? "]}\n" : "\n]}\n");
    try {
      Path parent = file.toAbsolutePath().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(file, text, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
