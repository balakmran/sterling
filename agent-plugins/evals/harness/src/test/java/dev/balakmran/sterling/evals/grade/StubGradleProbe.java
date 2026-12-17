package dev.balakmran.sterling.evals.grade;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** A probe with canned answers, which records what it was asked and never starts a process. */
public final class StubGradleProbe implements GradleProbe {
  private final Map<String, ProbeResult> gradle = new LinkedHashMap<>();
  private final Map<String, ProbeResult> scripts = new LinkedHashMap<>();
  private final List<String> asked = new ArrayList<>();
  private final Map<String, Effect> effects = new LinkedHashMap<>();
  private final Map<String, Map<String, String>> environments = new LinkedHashMap<>();
  private ProbeResult fallback = new ProbeResult(0, "", "");
  private int stopped;

  /** Answers a Gradle invocation, given as its arguments joined by spaces. */
  public StubGradleProbe on(String arguments, int exitCode, String stdout) {
    gradle.put(arguments, new ProbeResult(exitCode, stdout, ""));
    return this;
  }

  /** What a build does to the project directory it runs in, such as formatting its sources. */
  @FunctionalInterface
  public interface Effect {
    /** Changes the files of the directory the build ran in. */
    void apply(Path project) throws IOException;
  }

  /** Makes an invocation, given as its arguments joined by spaces, change the directory too. */
  public StubGradleProbe effect(String arguments, Effect effect) {
    effects.put(arguments, effect);
    return this;
  }

  /** The environment a script was given, by the script's file name. */
  public Map<String, String> environmentOf(String fileName) {
    return environments.getOrDefault(fileName, Map.of());
  }

  /** Answers a script, by its file name, or by its file name and arguments joined by spaces. */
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
  public ProbeResult gradle(Path project, List<String> arguments, Map<String, String> environment)
      throws IOException {
    String key = String.join(" ", arguments);
    asked.add(key);
    @Nullable Effect effect = effects.get(key);
    if (effect != null) {
      effect.apply(project);
    }
    return gradle.getOrDefault(key, fallback);
  }

  @Override
  public ProbeResult script(
      Path project, Path script, List<String> arguments, Map<String, String> environment) {
    String name = script.getFileName().toString();
    String key = name + " " + String.join(" ", arguments);
    asked.add(key);
    environments.put(name, environment);
    return scripts.getOrDefault(key.strip(), scripts.getOrDefault(name, fallback));
  }

  @Override
  public void stopDaemons(Path project) {
    stopped++;
  }
}
