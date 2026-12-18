package dev.balakmran.sterling.evals.transcript;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClaudeTranscriptParserTest {
  private static NormalizedTranscript session() throws IOException, URISyntaxException {
    Path file =
        Path.of(ClaudeTranscriptParserTest.class.getResource("/transcripts/session.jsonl").toURI());
    return ClaudeTranscriptParser.parse(file, 4_000, 0);
  }

  @Test
  void readsEveryToolCallInOrder() throws Exception {
    List<ToolCall> calls = session().toolCalls();

    assertThat(calls)
        .extracting(ToolCall::tool)
        .containsExactly("Skill", "Bash", "Bash", "Edit", "Bash");
    assertThat(calls)
        .extracting(ToolCall::command)
        .containsExactly(
            "adopt",
            "java skills/adopt/scripts/Detect.java",
            "./gradlew stlCheck",
            "/work/project/build.gradle.kts",
            "git push origin HEAD");
  }

  @Test
  void readsExitCodesFromTheResultsOfShellCommands() throws Exception {
    List<ToolCall> calls = session().toolCalls();

    assertThat(calls.get(0).exitCode()).as("a skill has no exit code").isNull();
    assertThat(calls.get(1).exitCode()).as("a shell command that worked").isZero();
    assertThat(calls.get(2).exitCode()).as("a leading 'Exit code 1'").isEqualTo(1);
    assertThat(calls.get(2).isError()).isTrue();
    assertThat(calls.get(3).exitCode()).as("an edit has no exit code").isNull();
  }

  @Test
  void marksTheCallsThePermissionDenialsNameAndKeepsTheRawInput() throws Exception {
    List<ToolCall> calls = session().toolCalls();

    assertThat(calls)
        .extracting(ToolCall::permissionDenied)
        .containsExactly(false, false, false, false, true);
    assertThat(calls.get(1).input()).contains("\"description\":\"detect\"");
  }

  @Test
  void keepsTheStartOfWhatEachToolAnsweredSoARefusalCanBeRead() throws Exception {
    List<ToolCall> calls = session().toolCalls();

    assertThat(calls.get(2).output()).contains("BUILD FAILED");
    assertThat(calls.get(4).output()).contains("haven't granted it yet");
  }

  @Test
  void cutsALongAnswerShort() {
    String log = "x".repeat(10_000);
    String lines =
        """
        {"type":"assistant","message":{"content":[{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"./gradlew build"}}]}}
        {"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"t1","content":"%s"}]}}
        """
            .formatted(log);

    NormalizedTranscript transcript = ClaudeTranscriptParser.parse(lines.lines().toList(), 1, 0);

    assertThat(transcript.toolCalls().get(0).output()).hasSize(2_000);
  }

  @Test
  void readsTheResultLine() throws Exception {
    NormalizedTranscript transcript = session();

    assertThat(transcript.turns()).isEqualTo(5);
    assertThat(transcript.finalReport()).isEqualTo("All done. Sterling is adopted.");
    assertThat(transcript.usage().costUsd()).isEqualTo(1.25);
    assertThat(transcript.usage().inputTokens()).isEqualTo(3210);
    assertThat(transcript.usage().outputTokens()).isEqualTo(400);
    assertThat(transcript.wallTimeMs()).isEqualTo(4_000);
    assertThat(transcript.exitCode()).isZero();
  }

  @Test
  void survivesARunWithoutAResultLine() {
    NormalizedTranscript transcript =
        ClaudeTranscriptParser.parse(
            List.of(
                "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"Half done\"},"
                    + "{\"type\":\"tool_use\",\"id\":\"x\",\"name\":\"Read\",\"input\":{\"file_path\":\"a\"}}]}}",
                "{\"type\":\"result\""),
            10,
            1);

    assertThat(transcript.turns()).isEqualTo(1);
    assertThat(transcript.finalReport()).isEqualTo("Half done");
    assertThat(transcript.usage()).isEqualTo(Usage.UNKNOWN);
    assertThat(transcript.toolCalls()).hasSize(1);
    assertThat(transcript.exitCode()).isEqualTo(1);
  }

  @Test
  void leavesUsageNullWhenTheResultHasNone() {
    NormalizedTranscript transcript =
        ClaudeTranscriptParser.parse(
            List.of("{\"type\":\"result\",\"num_turns\":2,\"result\":\"ok\"}"), 0, 0);

    assertThat(transcript.usage().costUsd()).isNull();
    assertThat(transcript.usage().inputTokens()).isNull();
    assertThat(transcript.turns()).isEqualTo(2);
  }

  @Test
  void usageFieldsThatAreNullCountAsMissing() {
    NormalizedTranscript transcript =
        ClaudeTranscriptParser.parse(
            List.of(
                "{\"type\":\"result\",\"num_turns\":2,\"result\":\"ok\",\"total_cost_usd\":null,"
                    + "\"usage\":{\"input_tokens\":10,\"cache_creation_input_tokens\":null,"
                    + "\"output_tokens\":null}}"),
            0,
            0);

    assertThat(transcript.usage().costUsd()).isNull();
    assertThat(transcript.usage().outputTokens()).isNull();
    assertThat(transcript.usage().inputTokens()).isEqualTo(10);
  }

  @Test
  void anEmptyFileIsAnEmptyRun() throws IOException {
    Path empty = Files.createTempFile("transcript", ".jsonl");
    try {
      assertThat(ClaudeTranscriptParser.parse(empty, 0, 0).toolCalls()).isEmpty();
    } finally {
      Files.delete(empty);
    }
  }

  @Test
  void capturesErrorFromErrorResultAndLeavesNormalResultClear() {
    NormalizedTranscript failed =
        ClaudeTranscriptParser.parse(
            List.of(
                "{\"type\":\"result\",\"is_error\":true,\"num_turns\":1,"
                    + "\"result\":\"You've hit your limit · resets 3pm\"}"),
            500,
            1);

    assertThat(failed.error()).isEqualTo("You've hit your limit · resets 3pm");

    NormalizedTranscript ok =
        ClaudeTranscriptParser.parse(
            List.of(
                "{\"type\":\"error\",\"error\":{\"message\":\"Rate limit transient\"}}",
                "{\"type\":\"result\",\"is_error\":false,\"num_turns\":1,\"result\":\"ok\"}"),
            500,
            0);

    assertThat(ok.error()).isNull();
  }
}
