package dev.balakmran.sterling.evals.grade;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A probe with canned answers, which records what it was asked and never starts a process. */
public final class StubGradleProbe implements GradleProbe {
  private final Map<String, ProbeResult> gradle = new LinkedHashMap<>();
  private final Map<String, ProbeResult> scripts = new LinkedHashMap<>();
  private final List<String> asked = new ArrayList<>();
  private ProbeResult fallback = new ProbeResult(0, "", "");
  private int stopped;

  /** Answers a Gradle invocation, given as its arguments joined by spaces. */
  public StubGradleProbe on(String arguments, int exitCode, String stdout) {
    gradle.put(arguments, new ProbeResult(exitCode, stdout, ""));
    return this;
  }

  /** Answers a script, by its file name. */
  public StubGradleProbe script(String fileName, int exitCode, String stdout) {
    scripts.put(fileName, new ProbeResult(exitCode, stdout, ""));
    return this;
  }

  /** Answers everything not otherwise answered. */
  public StubGradleProbe otherwise(int exitCode) {
    fallback = new ProbeResult(exitCode, "", "");
    return this;
  }

  /** The invocations so far, as arguments joined by spaces. */
  public List<String> asked() {
    return List.copyOf(asked);
  }

  /** How many times the daemons were stopped. */
  public int stopped() {
    return stopped;
  }

  @Override
  public ProbeResult gradle(Path project, List<String> arguments, Map<String, String> environment) {
    String key = String.join(" ", arguments);
    asked.add(key);
    return gradle.getOrDefault(key, fallback);
  }

  @Override
  public ProbeResult script(
      Path project, Path script, List<String> arguments, Map<String, String> environment) {
    asked.add(script.getFileName() + " " + String.join(" ", arguments));
    return scripts.getOrDefault(script.getFileName().toString(), fallback);
  }

  @Override
  public void stopDaemons(Path project) {
    stopped++;
  }
}
