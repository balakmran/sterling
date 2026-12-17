package dev.balakmran.sterling.evals.agent;

import dev.balakmran.sterling.evals.process.Processes;
import dev.balakmran.sterling.evals.transcript.CopilotTranscriptParser;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs GitHub Copilot CLI headless: {@code copilot -p} with the plugin loaded from a directory, all
 * tools allowed, and the stream of JSON events as the transcript.
 *
 * <p>What Copilot keeps (plugins, settings, trusted folders, sessions, logs) lives in {@code
 * COPILOT_HOME}, which a run points at a directory of its own in the work directory, so nothing the
 * user installed or changed reaches a run and nothing a run does reaches the user. {@code HOME}
 * stays as it is, since Gradle, the JDK and git need it. The sign-in survives the isolation:
 * Copilot keeps it in the operating system's credential store, not in {@code COPILOT_HOME}. Where
 * it has no credential store, set {@code COPILOT_GITHUB_TOKEN}, {@code GH_TOKEN} or {@code
 * GITHUB_TOKEN}, which the child inherits.
 *
 * <p>Copilot doesn't read a skill's {@code allowed-tools}, so there is no way to run it with the
 * skills' own pre-approval of their scripts, and the permission audit isn't offered for it.
 */
public final class CopilotAdapter implements AgentAdapter {
  /** The file next to the transcript that Copilot writes its final usage statistics to. */
  public static final String USAGE_FILE = "copilot-usage.json";

  private static final Duration TIMEOUT = Duration.ofMinutes(60);

  private final String executable;
  private final Path gradleUserHome;

  /**
   * Creates an adapter that finds {@code copilot} on the {@code PATH}.
   *
   * @throws IllegalStateException if {@code copilot} isn't on the {@code PATH}
   */
  public CopilotAdapter() {
    this(
        Processes.find("copilot")
            .orElseThrow(() -> new IllegalStateException("copilot is not on PATH."))
            .toString(),
        GradleHome.find());
  }

  /**
   * Creates an adapter for a given executable.
   *
   * @param executable the program to run
   * @param gradleUserHome Gradle's user home, which the agent's file tools may use when it exists
   */
  public CopilotAdapter(String executable, Path gradleUserHome) {
    this.executable = executable;
    this.gradleUserHome = gradleUserHome;
  }

  @Override
  public String name() {
    return "copilot";
  }

  @Override
  public boolean headless() {
    return true;
  }

  /**
   * The command line for a run.
   *
   * <p>All tools are allowed, since nobody can answer a prompt, and the agent's file tools may
   * reach the plugin (the skills read their reference files from it) and Gradle's user home, on top
   * of the project and the system's temporary directory. GitHub's own MCP server is off, so the
   * agent can't open a pull request through it, and so is the question tool. {@code fix-cves} may
   * also fetch URLs, since upgrade paths come from the libraries' own release notes.
   *
   * @param context the run
   * @return the program and its arguments
   */
  public List<String> command(RunContext context) {
    List<String> command = new ArrayList<>();
    command.add(executable);
    command.addAll(List.of("-p", context.prompt()));
    command.addAll(List.of("--output-format", "json"));
    command.add("--allow-all-tools");
    if (context.skill().equals("fix-cves")) {
      command.add("--allow-all-urls");
    }
    command.addAll(List.of("--plugin-dir", context.plugin().toString()));
    command.addAll(List.of("--add-dir", context.plugin().toString()));
    if (Files.isDirectory(gradleUserHome)) {
      command.addAll(List.of("--add-dir", gradleUserHome.toString()));
    }
    command.addAll(List.of("--disable-builtin-mcps", "--no-ask-user", "--no-auto-update"));
    command.addAll(List.of("--usage-output-file", context.work().resolve(USAGE_FILE).toString()));
    String model = context.model();
    if (model != null) {
      command.addAll(List.of("--model", model));
    }
    return command;
  }

  /**
   * The environment variables added for a run: Copilot's own state in the work directory, and the
   * advisory database when the fixture has one.
   *
   * @param context the run
   * @return the variables
   */
  public Map<String, String> environment(RunContext context) {
    Map<String, String> environment = new LinkedHashMap<>();
    environment.put("COPILOT_HOME", context.work().resolve("copilot-home").toString());
    Path osv = context.osv();
    if (osv != null) {
      environment.put("STERLING_OSV_DATABASE", osv.toString());
    }
    return environment;
  }

  @Override
  public AgentResult run(RunContext context) throws IOException, InterruptedException {
    Files.createDirectories(context.work().resolve("copilot-home"));
    Path stdout = context.work().resolve("transcript.jsonl");
    Path stderr = context.work().resolve("raw-agent.log");
    long start = System.nanoTime();
    int code =
        Processes.run(
            command(context), context.project(), environment(context), stdout, stderr, TIMEOUT);
    long wallTimeMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
    return new AgentResult(code, wallTimeMs, stdout, stderr);
  }

  @Override
  public NormalizedTranscript parse(AgentResult result) throws IOException {
    return CopilotTranscriptParser.parse(
        result.stdout(),
        result.stdout().resolveSibling(USAGE_FILE),
        result.wallTimeMs(),
        result.exitCode());
  }
}
