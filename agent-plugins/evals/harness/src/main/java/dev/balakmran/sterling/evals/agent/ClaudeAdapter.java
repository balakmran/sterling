package dev.balakmran.sterling.evals.agent;

import dev.balakmran.sterling.evals.process.Processes;
import dev.balakmran.sterling.evals.transcript.ClaudeTranscriptParser;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs Claude Code headless: {@code claude -p} with the plugin loaded from a directory, project and
 * local settings only (so the user's own never leak into a run), edits accepted, and the stream of
 * JSON events as the transcript.
 */
public final class ClaudeAdapter implements AgentAdapter {
  private static final Duration TIMEOUT = Duration.ofMinutes(60);
  private static final List<String> TOOLS =
      List.of("Read", "Edit", "Write", "Glob", "Grep", "Skill");

  private final String executable;

  /**
   * Creates an adapter that finds {@code claude} on the {@code PATH}.
   *
   * @throws IllegalStateException if {@code claude} isn't on the {@code PATH}
   */
  public ClaudeAdapter() {
    this(
        Processes.find("claude")
            .orElseThrow(() -> new IllegalStateException("claude is not on PATH."))
            .toString());
  }

  /**
   * Creates an adapter for a given executable.
   *
   * @param executable the program to run
   */
  public ClaudeAdapter(String executable) {
    this.executable = executable;
  }

  @Override
  public String name() {
    return "claude";
  }

  @Override
  public boolean headless() {
    return true;
  }

  /**
   * The command line for a run.
   *
   * <p>The allowed tools are the file tools, {@code Skill} and, unless auditing permissions, {@code
   * Bash}; {@code fix-cves} also gets the web tools, since upgrade paths come from the libraries'
   * own release notes.
   *
   * @param context the run
   * @return the program and its arguments
   */
  public List<String> command(RunContext context) {
    List<String> command = new ArrayList<>();
    command.add(executable);
    command.addAll(List.of("-p", context.prompt()));
    command.addAll(List.of("--plugin-dir", context.plugin().toString()));
    command.addAll(List.of("--setting-sources", "project,local"));
    command.addAll(List.of("--permission-mode", "acceptEdits"));
    command.add("--allowedTools");
    if (!context.auditPermissions()) {
      command.add("Bash");
    }
    command.addAll(TOOLS);
    if (context.skill().equals("fix-cves")) {
      command.addAll(List.of("WebFetch", "WebSearch"));
    }
    command.addAll(List.of("--output-format", "stream-json", "--verbose"));
    command.add("--no-session-persistence");
    String model = context.model();
    if (model != null) {
      command.addAll(List.of("--model", model));
    }
    return command;
  }

  /**
   * The environment variables added for a run: auto memory off, so what the user's Claude learned
   * can't change a result, and the advisory database when the fixture has one.
   *
   * @param context the run
   * @return the variables
   */
  public Map<String, String> environment(RunContext context) {
    Map<String, String> environment = new LinkedHashMap<>();
    environment.put("CLAUDE_CODE_DISABLE_AUTO_MEMORY", "1");
    Path osv = context.osv();
    if (osv != null) {
      environment.put("STERLING_OSV_DATABASE", osv.toString());
    }
    return environment;
  }

  @Override
  public AgentResult run(RunContext context) throws IOException, InterruptedException {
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
    return ClaudeTranscriptParser.parse(result.stdout(), result.wallTimeMs(), result.exitCode());
  }
}
