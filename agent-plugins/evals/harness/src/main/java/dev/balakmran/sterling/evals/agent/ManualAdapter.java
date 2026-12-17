package dev.balakmran.sterling.evals.agent;

import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Stands in for an agent that something else plays: another harness, or a person. It prints where
 * the project, the plugin and the prompt are, and {@code verify} grades the project afterwards.
 */
public final class ManualAdapter implements AgentAdapter {
  private final PrintStream out;

  /**
   * Creates an adapter that prints to a stream.
   *
   * @param out where the instructions go
   */
  public ManualAdapter(PrintStream out) {
    this.out = out;
  }

  @Override
  public String name() {
    return "manual";
  }

  @Override
  public boolean headless() {
    return false;
  }

  /**
   * The instructions for playing the agent.
   *
   * @param context the run
   * @return the lines to print
   */
  public List<String> instructions(RunContext context) {
    List<String> lines = new ArrayList<>();
    lines.add("project: " + context.project());
    lines.add("plugin:  " + context.plugin());
    lines.add("prompt:  " + context.work().resolve("prompt.txt"));
    if (context.osv() != null) {
      lines.add("run the agent with STERLING_OSV_DATABASE=" + context.osv());
    }
    lines.add("then: evals verify " + context.work());
    return lines;
  }

  @Override
  public AgentResult run(RunContext context) throws IOException {
    instructions(context).forEach(out::println);
    Path stdout = context.work().resolve("transcript.jsonl");
    Path stderr = context.work().resolve("raw-agent.log");
    Files.writeString(stdout, "", StandardCharsets.UTF_8);
    Files.writeString(stderr, "", StandardCharsets.UTF_8);
    return new AgentResult(0, 0, stdout, stderr);
  }

  @Override
  public NormalizedTranscript parse(AgentResult result) {
    return NormalizedTranscript.empty();
  }
}
