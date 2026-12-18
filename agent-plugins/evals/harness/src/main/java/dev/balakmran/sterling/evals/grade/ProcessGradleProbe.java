package dev.balakmran.sterling.evals.grade;

import dev.balakmran.sterling.evals.process.Processes;
import dev.balakmran.sterling.evals.workspace.SimulatedRelease;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A probe that runs the project's wrapper and the JDK's {@code java} as child processes. */
public final class ProcessGradleProbe implements GradleProbe {
  private static final Duration GRADLE_TIMEOUT = Duration.ofMinutes(20);
  private static final Duration SCRIPT_TIMEOUT = Duration.ofMinutes(10);

  /** Creates a probe. */
  public ProcessGradleProbe() {}

  @Override
  public ProbeResult gradle(Path project, List<String> arguments, Map<String, String> environment)
      throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(SimulatedRelease.wrapper(project).toString());
    command.addAll(List.of("--console=plain", "-q"));
    command.addAll(arguments);
    return capture(command, project, environment, GRADLE_TIMEOUT);
  }

  @Override
  public ProbeResult script(
      Path project, Path script, List<String> arguments, Map<String, String> environment)
      throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(java());
    command.add(script.toString());
    command.addAll(arguments);
    return capture(command, project, environment, SCRIPT_TIMEOUT);
  }

  @Override
  public void stopDaemons(Path project) throws IOException, InterruptedException {
    Path wrapper = SimulatedRelease.wrapper(project);
    if (!Files.isRegularFile(wrapper)) {
      return;
    }
    capture(List.of(wrapper.toString(), "--stop"), project, Map.of(), Duration.ofMinutes(2));
  }

  private static ProbeResult capture(
      List<String> command, Path directory, Map<String, String> environment, Duration timeout)
      throws IOException, InterruptedException {
    Processes.Captured captured = Processes.capture(command, directory, environment, timeout);
    return new ProbeResult(captured.exitCode(), captured.stdout(), captured.stderr());
  }

  // The JDK running the harness, so a script runs on the Java the harness was started with.
  private static String java() {
    String name = Processes.isWindows() ? "java.exe" : "java";
    return Path.of(System.getProperty("java.home"), "bin", name).toString();
  }
}
