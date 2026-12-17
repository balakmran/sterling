package dev.balakmran.sterling.evals;

import dev.balakmran.sterling.evals.agent.AgentAdapter;
import dev.balakmran.sterling.evals.agent.AgentResult;
import dev.balakmran.sterling.evals.agent.RunContext;
import dev.balakmran.sterling.evals.transcript.ClaudeTranscriptParser;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.jspecify.annotations.Nullable;

/**
 * An agent that does what a test says: writes a canned stream-json transcript, makes a commit in
 * the project and, on request, a report of something broken. It starts no process.
 */
final class FakeAdapter implements AgentAdapter {
  /** What the agent does to the project in a trial, besides committing. */
  @FunctionalInterface
  interface Play {
    void play(RunContext context, int trial) throws IOException;
  }

  private final List<RunContext> contexts = new ArrayList<>();
  private final Play play;
  private final int[] turns;
  private final double cost;
  private @Nullable String defaultModel;

  FakeAdapter(Play play, double cost, int... turns) {
    this.play = play;
    this.cost = cost;
    this.turns = turns;
  }

  /** Makes this agent fall back to a model when none is asked for. */
  FakeAdapter defaultingTo(String model) {
    this.defaultModel = model;
    return this;
  }

  @Override
  public @Nullable String defaultModel() {
    return defaultModel;
  }

  /** The contexts the runner gave, one per trial. */
  List<RunContext> contexts() {
    return contexts;
  }

  @Override
  public String name() {
    return "claude";
  }

  @Override
  public boolean headless() {
    return true;
  }

  @Override
  public AgentResult run(RunContext context) throws IOException {
    contexts.add(context);
    int trial = contexts.size();
    commit(context.project(), trial);
    play.play(context, trial);
    Path stdout = context.work().resolve("transcript.jsonl");
    Path stderr = context.work().resolve("raw-agent.log");
    int count = turns[Math.min(trial, turns.length) - 1];
    Files.writeString(
        stdout,
        """
        {"type":"assistant","message":{"id":"m1","content":[{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"git status"}}]}}
        {"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"t1","content":"clean"}]}}
        {"type":"result","num_turns":%d,"result":"done","total_cost_usd":%s,"usage":{"input_tokens":1,"output_tokens":2}}
        """
            .formatted(count, cost),
        StandardCharsets.UTF_8);
    Files.writeString(stderr, "no errors\n", StandardCharsets.UTF_8);
    return new AgentResult(0, 1_000L * trial, stdout, stderr);
  }

  @Override
  public NormalizedTranscript parse(AgentResult result) throws IOException {
    return ClaudeTranscriptParser.parse(result.stdout(), result.wallTimeMs(), result.exitCode());
  }

  private static void commit(Path project, int trial) throws IOException {
    try (Git git = Git.open(project.toFile())) {
      Files.writeString(project.resolve("change-" + trial + ".txt"), "change\n");
      git.add().addFilepattern(".").call();
      git.commit()
          .setMessage("feat: change " + trial)
          .setAuthor("Agent", "agent@example.com")
          .setCommitter("Agent", "agent@example.com")
          .call();
    } catch (GitAPIException e) {
      throw new IOException(e);
    }
  }
}
