package dev.balakmran.sterling.evals.grade;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * How graders run Gradle and the agent plugin's scripts in the agent's project.
 *
 * <p>Graders ask the probe and never spawn a process themselves, so tests give them a stub with the
 * outputs of a known project, offline and without starting Gradle.
 */
public interface GradleProbe {

  /**
   * Runs the project's own Gradle wrapper, quietly and without a console.
   *
   * @param project the project directory
   * @param arguments the tasks and options
   * @param environment variables added to the environment
   * @return the exit code and both output streams
   * @throws IOException if Gradle can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  ProbeResult gradle(Path project, List<String> arguments, Map<String, String> environment)
      throws IOException, InterruptedException;

  /**
   * Runs a Java source file as a script, as the agent plugin's scripts are run: {@code java
   * Scan.java}.
   *
   * @param project the directory to run in
   * @param script the source file
   * @param arguments the script's arguments
   * @param environment variables added to the environment
   * @return the exit code and both output streams
   * @throws IOException if Java can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  ProbeResult script(
      Path project, Path script, List<String> arguments, Map<String, String> environment)
      throws IOException, InterruptedException;

  /**
   * Stops the project's Gradle daemons, to give back the memory a run took.
   *
   * @param project the project directory
   * @throws IOException if Gradle can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  void stopDaemons(Path project) throws IOException, InterruptedException;

  /**
   * Whether tasks succeed in the project.
   *
   * @param project the project directory
   * @param arguments the tasks and options
   * @return true when Gradle exits with 0
   * @throws IOException if Gradle can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  default boolean succeeds(Path project, String... arguments)
      throws IOException, InterruptedException {
    return gradle(project, List.of(arguments), Map.of()).succeeded();
  }

  /**
   * Sterling's configuration, one JSON object per project, from {@code stlInfo --json}.
   *
   * @param project the project directory
   * @return the JSON lines, which are empty when Gradle failed
   * @throws IOException if Gradle can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  default List<String> stlInfo(Path project) throws IOException, InterruptedException {
    ProbeResult result = gradle(project, List.of("stlInfo", "--json"), Map.of());
    if (!result.succeeded()) {
      return List.of();
    }
    return result.stdout().lines().filter(line -> line.startsWith("{")).toList();
  }
}
