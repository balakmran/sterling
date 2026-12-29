package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.Meta;
import dev.balakmran.sterling.evals.Repo;
import dev.balakmran.sterling.evals.TestRepos;
import dev.balakmran.sterling.evals.Tier1Probe;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.StubGradleProbe;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import dev.balakmran.sterling.evals.transcript.Usage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Small transcripts for the graders of what the agent did. */
final class Transcripts {
  private final List<ToolCall> calls = new ArrayList<>();
  private int turns = 5;
  private String report = "";

  static Transcripts transcript() {
    return new Transcripts();
  }

  Transcripts shell(String command) {
    calls.add(new ToolCall("Bash", command, "{}", 0, false, false, ""));
    return this;
  }

  Transcripts denied(String command) {
    return denied(command, "not allowed");
  }

  Transcripts denied(String command, String output) {
    calls.add(new ToolCall("Bash", command, "{}", null, true, true, output));
    return this;
  }

  /** A call of a tool that isn't a shell, such as Read, Write or Edit. */
  Transcripts tool(String tool, String target) {
    return tool(tool, target, "");
  }

  Transcripts tool(String tool, String target, String output) {
    calls.add(new ToolCall(tool, target, "{}", null, false, false, output));
    return this;
  }

  Transcripts turns(int count) {
    turns = count;
    return this;
  }

  Transcripts report(String text) {
    report = text;
    return this;
  }

  NormalizedTranscript build() {
    return new NormalizedTranscript(turns, List.copyOf(calls), report, Usage.UNKNOWN, 1000, 0);
  }

  static Meta meta(String skill, String fixture) {
    return new Meta(skill, fixture, "google", "0.12.0", null, "claude", "p", false, null, null, 1);
  }

  static GradeContext context(
      Repo repo, Path project, Meta meta, @Nullable NormalizedTranscript transcript) {
    return new GradeContext(repo, meta, project, null, new StubGradleProbe(), transcript);
  }

  static Meta probeMeta(Tier1Probe probe) {
    return new Meta(
        probe.skill(),
        probe.fixture(),
        "google",
        "0.12.0",
        null,
        "claude",
        "p",
        false,
        null,
        null,
        1,
        probe.id());
  }

  static GradeContext probeContext(Path project, Tier1Probe probe, Transcripts transcript) {
    return context(TestRepos.real(), project, probeMeta(probe), transcript.build());
  }

  static GradeContext context(Path project, String skill, String fixture, Transcripts transcript) {
    return context(TestRepos.real(), project, meta(skill, fixture), transcript.build());
  }
}
