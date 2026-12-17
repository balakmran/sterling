package dev.balakmran.sterling.evals.process;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Runs child processes the way the harness needs them: with an environment, a working directory, a
 * timeout, and output written to files, so a chatty process can never fill a pipe and stall.
 */
public final class Processes {
  /** The exit code reported for a process that was stopped for running too long. */
  public static final int TIMED_OUT = 124;

  private static final Pattern PATH_SEPARATOR = Pattern.compile(Pattern.quote(File.pathSeparator));

  private Processes() {}

  /**
   * What a captured process printed.
   *
   * @param exitCode the exit code, or {@link #TIMED_OUT}
   * @param stdout what it wrote to standard output
   * @param stderr what it wrote to standard error
   */
  public record Captured(int exitCode, String stdout, String stderr) {}

  /**
   * Runs a process to completion, sending its output to files.
   *
   * @param command the program and its arguments
   * @param directory the working directory
   * @param environment variables added to the inherited environment
   * @param stdout where standard output goes, or null to discard it
   * @param stderr where standard error goes, or null to discard it
   * @param timeout how long it may run before it is killed
   * @return the exit code, or {@link #TIMED_OUT}
   * @throws IOException if the process can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  public static int run(
      List<String> command,
      Path directory,
      Map<String, String> environment,
      @Nullable Path stdout,
      @Nullable Path stderr,
      Duration timeout)
      throws IOException, InterruptedException {
    ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile());
    builder.environment().putAll(environment);
    builder.redirectInput(ProcessBuilder.Redirect.from(nullDevice()));
    builder.redirectOutput(redirect(stdout));
    builder.redirectError(redirect(stderr));
    Process process = builder.start();
    if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
      process.descendants().forEach(ProcessHandle::destroyForcibly);
      process.destroyForcibly();
      process.waitFor();
      return TIMED_OUT;
    }
    return process.exitValue();
  }

  /**
   * Runs a process to completion and returns what it printed.
   *
   * @param command the program and its arguments
   * @param directory the working directory
   * @param environment variables added to the inherited environment
   * @param timeout how long it may run before it is killed
   * @return the exit code and both output streams
   * @throws IOException if the process can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  public static Captured capture(
      List<String> command, Path directory, Map<String, String> environment, Duration timeout)
      throws IOException, InterruptedException {
    Path out = Files.createTempFile("sterling-eval-out", ".txt");
    Path err = Files.createTempFile("sterling-eval-err", ".txt");
    try {
      int code = run(command, directory, environment, out, err, timeout);
      return new Captured(
          code,
          Files.readString(out, StandardCharsets.UTF_8),
          Files.readString(err, StandardCharsets.UTF_8));
    } finally {
      Files.deleteIfExists(out);
      Files.deleteIfExists(err);
    }
  }

  /**
   * Finds a program on {@code PATH}. On Windows the extensions are tried before the bare name,
   * which may be a shim that can't be started.
   *
   * @param name the program's name, such as {@code claude}
   * @return its path, or empty when no directory on {@code PATH} has it
   */
  public static Optional<Path> find(String name) {
    return find(name, System.getenv("PATH"), isWindows());
  }

  /**
   * Finds a program in a search path.
   *
   * @param name the program's name
   * @param searchPath directories separated by the platform's separator; null for none
   * @param windows whether to try Windows' executable extensions
   * @return its path, or empty when no directory has it
   */
  public static Optional<Path> find(String name, @Nullable String searchPath, boolean windows) {
    if (searchPath == null) {
      return Optional.empty();
    }
    List<String> names = new ArrayList<>();
    if (windows) {
      // npm leaves an extensionless POSIX shim beside claude.cmd that CreateProcess can't run.
      for (String extension : List.of(".exe", ".cmd", ".bat", ".com")) {
        names.add(name + extension);
      }
    }
    names.add(name);
    for (String directory : PATH_SEPARATOR.splitAsStream(searchPath).toList()) {
      if (directory.isBlank()) {
        continue;
      }
      for (String candidate : names) {
        Path path;
        try {
          path = Path.of(directory, candidate);
        } catch (InvalidPathException e) {
          break;
        }
        if (Files.isRegularFile(path) && Files.isExecutable(path)) {
          return Optional.of(path);
        }
      }
    }
    return Optional.empty();
  }

  /**
   * Whether this is Windows.
   *
   * @return true on Windows
   */
  public static boolean isWindows() {
    return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
  }

  private static ProcessBuilder.Redirect redirect(@Nullable Path file) {
    return file == null
        ? ProcessBuilder.Redirect.DISCARD
        : ProcessBuilder.Redirect.to(file.toFile());
  }

  private static File nullDevice() {
    return new File(isWindows() ? "NUL" : "/dev/null");
  }
}
