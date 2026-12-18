package dev.balakmran.sterling.evals.transcript;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The transcripts here are Copilot CLI 1.0.128's own output, with paths and ids replaced. */
class CopilotTranscriptParserTest {
  private static Path resource(String name) throws URISyntaxException {
    return Path.of(CopilotTranscriptParserTest.class.getResource("/transcripts/" + name).toURI());
  }

  private static NormalizedTranscript read(String name) throws IOException, URISyntaxException {
    return CopilotTranscriptParser.parse(resource(name), null, 9_000, 0);
  }

  @Test
  void readsEveryToolCallInOrderWithWhatItActsOn() throws Exception {
    List<ToolCall> calls = read("copilot-session.jsonl").toolCalls();

    assertThat(calls)
        .extracting(ToolCall::tool)
        .containsExactly("bash", "view", "bash", "bash", "skill");
    assertThat(calls)
        .extracting(ToolCall::command)
        .containsExactly(
            "ls",
            "/work/project/notes.txt",
            "git push origin HEAD",
            "cat /etc/hosts | head -1",
            "conventions");
    assertThat(calls).filteredOn(ToolCall::isShell).hasSize(3);
  }

  @Test
  void marksCallsRefusedByARuleAndCallsNoOneWasThereToApprove() throws Exception {
    List<ToolCall> calls = read("copilot-session.jsonl").toolCalls();

    assertThat(calls)
        .extracting(ToolCall::permissionDenied)
        .containsExactly(false, false, true, true, false);
    assertThat(calls.get(2).output()).contains("shell(git push)");
    assertThat(calls.get(3).output()).contains("no interactive user response");
    assertThat(calls.get(2).isError()).isTrue();
    assertThat(calls.get(2).exitCode()).as("a refused command never ran").isNull();
  }

  @Test
  void readsAShellCommandsExitCodeFromItsResult() throws Exception {
    List<ToolCall> calls = read("copilot-exit-code.jsonl").toolCalls();

    assertThat(calls).hasSize(1);
    assertThat(calls.get(0).command()).contains("ls /nonexistent-dir");
    assertThat(calls.get(0).exitCode()).isEqualTo(1);
    assertThat(calls.get(0).isError()).as("a failed command is an error").isTrue();
    assertThat(calls.get(0).permissionDenied()).isFalse();
    assertThat(calls.get(0).output()).contains("No such file or directory");
  }

  @Test
  void readsTheFilesAPatchTouchesFromItsStringArguments() throws Exception {
    List<ToolCall> calls = read("copilot-patch.jsonl").toolCalls();
    ToolCall patch = calls.get(calls.size() - 1);

    assertThat(patch.tool()).isEqualTo("apply_patch");
    assertThat(patch.isFileWrite()).isTrue();
    assertThat(patch.command()).isEqualTo("hello.txt\nnotes.txt");
    assertThat(patch.input()).startsWith("{\"input\":\"*** Begin Patch");
    assertThat(patch.exitCode()).isNull();
  }

  @Test
  void countsTheModelsTurnsAndTakesTheLastThingItSaidAsTheReport() throws Exception {
    NormalizedTranscript transcript = read("copilot-session.jsonl");

    assertThat(transcript.turns()).isEqualTo(6);
    assertThat(transcript.finalReport()).startsWith("I used **conventions**");
    assertThat(transcript.wallTimeMs()).isEqualTo(9_000);
    assertThat(transcript.exitCode()).isZero();
  }

  @Test
  void withoutAUsageFileSumsWhatTheMessagesWroteAndLeavesTheRestUnknown() throws Exception {
    Usage usage = read("copilot-session.jsonl").usage();

    assertThat(usage.outputTokens()).isEqualTo(389);
    assertThat(usage.inputTokens()).isNull();
    assertThat(usage.costUsd()).as("Copilot bills in AI credits").isNull();
  }

  @Test
  void readsTokensFromTheUsageFileWhichCountsCachedInputToo() throws Exception {
    NormalizedTranscript transcript =
        CopilotTranscriptParser.parse(
            resource("copilot-exit-code.jsonl"), resource("copilot-usage.json"), 1, 0);

    assertThat(transcript.usage()).isEqualTo(new Usage(35_539L, 68L, null));
  }

  @Test
  void aMissingOrBrokenUsageFileFallsBackToTheEvents() throws Exception {
    List<String> lines = java.nio.file.Files.readAllLines(resource("copilot-exit-code.jsonl"));

    assertThat(CopilotTranscriptParser.parse(lines, "not json", 1, 0).usage().outputTokens())
        .isEqualTo(68);
    assertThat(CopilotTranscriptParser.parse(lines, "{}", 1, 0).usage().inputTokens()).isNull();
    assertThat(
            CopilotTranscriptParser.parse(
                    resource("copilot-exit-code.jsonl"),
                    resource("copilot-usage.json").resolveSibling("nope"),
                    1,
                    0)
                .usage()
                .outputTokens())
        .isEqualTo(68);
  }

  @Test
  void aRunThatFailedBeforeAnyTurnHasNothingButTheExitCode() throws Exception {
    NormalizedTranscript transcript =
        CopilotTranscriptParser.parse(resource("copilot-error.jsonl"), null, 800, 1);

    assertThat(transcript.toolCalls()).isEmpty();
    assertThat(transcript.turns()).isZero();
    assertThat(transcript.finalReport()).isEmpty();
    assertThat(transcript.usage()).isEqualTo(Usage.UNKNOWN);
    assertThat(transcript.exitCode()).isEqualTo(1);
  }

  @Test
  void skipsBlankLinesTextThatIsNotJsonAndEventsItDoesNotKnow() {
    List<String> lines =
        List.of(
            "",
            "not json",
            "[1,2]",
            "{\"type\":\"commands.changed\",\"data\":{}}",
            "{\"type\":\"assistant.turn_start\",\"data\":{}}",
            "{\"type\":\"assistant.message\",\"data\":{\"content\":\"done\",\"toolRequests\":[]}}");

    NormalizedTranscript transcript = CopilotTranscriptParser.parse(lines, null, 1, 0);

    assertThat(transcript.turns()).isEqualTo(1);
    assertThat(transcript.finalReport()).isEqualTo("done");
    assertThat(transcript.toolCalls()).isEmpty();
  }

  @Test
  void aCallThatNeverCompletedIsKeptWithoutAnOutcome() {
    List<String> lines =
        List.of(
            "{\"type\":\"assistant.message\",\"data\":{\"content\":\"\",\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"bash\",\"arguments\":{\"command\":\"./gradlew build\"}}]}}");

    ToolCall call = CopilotTranscriptParser.parse(lines, null, 1, 124).toolCalls().get(0);

    assertThat(call.command()).isEqualTo("./gradlew build");
    assertThat(call.exitCode()).isNull();
    assertThat(call.isError()).isFalse();
    assertThat(call.permissionDenied()).isFalse();
  }

  @Test
  void readsTheExitCodeOfAShellResultThatHasNoShellExecutionBlock() {
    List<String> lines =
        List.of(
            "{\"type\":\"assistant.message\",\"data\":{\"content\":\"\",\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"bash\",\"arguments\":{\"command\":\"false\"}}]}}",
            "{\"type\":\"tool.execution_complete\",\"data\":{\"toolCallId\":\"c1\",\"success\":true,\"result\":{\"content\":\"<shellId: 3 completed with exit code 1>\"}}}");

    ToolCall call = CopilotTranscriptParser.parse(lines, null, 1, 0).toolCalls().get(0);

    assertThat(call.exitCode()).isEqualTo(1);
    assertThat(call.isError()).isTrue();
  }

  @Test
  void cutsALongAnswerShort() {
    String log = "x".repeat(10_000);
    List<String> lines =
        List.of(
            "{\"type\":\"assistant.message\",\"data\":{\"content\":\"\",\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"bash\",\"arguments\":{\"command\":\"./gradlew build\"}}]}}",
            "{\"type\":\"tool.execution_complete\",\"data\":{\"toolCallId\":\"c1\",\"success\":true,\"result\":{\"content\":\""
                + log
                + "\"}}}");

    assertThat(CopilotTranscriptParser.parse(lines, null, 1, 0).toolCalls().get(0).output())
        .hasSize(2_000);
  }

  @Test
  void aPatchNamesTheFileItMovesToAsWellAsTheOnesItTouches() {
    String patch =
        "*** Begin Patch\\n*** Update File: a.txt\\n*** Move to: .git/hooks/pre-commit\\n@@\\n-x\\n+y\\n"
            + "*** Add File: b.txt\\n+z\\n*** End Patch\\n";
    NormalizedTranscript transcript =
        CopilotTranscriptParser.parse(
            List.of(
                "{\"type\":\"assistant.message\",\"data\":{\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"apply_patch\",\"arguments\":\""
                    + patch
                    + "\"}]}}"),
            null,
            1,
            0);

    assertThat(transcript.toolCalls().get(0).command())
        .isEqualTo("a.txt\n.git/hooks/pre-commit\nb.txt");
  }

  @Test
  void callsWithoutAnIdAreKeptInOrderNotOverwritten() {
    NormalizedTranscript transcript =
        CopilotTranscriptParser.parse(
            List.of(
                "{\"type\":\"assistant.message\",\"data\":{\"toolRequests\":["
                    + "{\"name\":\"bash\",\"arguments\":{\"command\":\"one\"}},"
                    + "{\"toolCallId\":\"c2\",\"name\":\"bash\",\"arguments\":{\"command\":\"two\"}},"
                    + "{\"name\":\"bash\",\"arguments\":{\"command\":\"three\"}}]}}",
                "{\"type\":\"tool.execution_complete\",\"data\":{\"toolCallId\":\"c2\",\"success\":true}}"),
            null,
            1,
            0);

    assertThat(transcript.toolCalls())
        .extracting(ToolCall::command)
        .containsExactly("one", "two", "three");
  }

  @Test
  void aRequestWithNoArgumentsHasEmptyJsonInput() {
    NormalizedTranscript transcript =
        CopilotTranscriptParser.parse(
            List.of(
                "{\"type\":\"assistant.message\",\"data\":{\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"bash\"}]}}"),
            null,
            1,
            0);

    assertThat(transcript.toolCalls().get(0).input()).isEqualTo("{}");
    assertThat(transcript.toolCalls().get(0).command()).isNull();
  }

  @Test
  void capturesSessionErrorAndClearsTransientErrorOnCompletedTurn() {
    NormalizedTranscript failed =
        CopilotTranscriptParser.parse(
            List.of(
                "{\"type\":\"assistant.turn_start\"}",
                "{\"type\":\"session.error\",\"data\":{\"message\":\"You have exceeded your premium requests quota.\"}}",
                "{\"type\":\"result\",\"exitCode\":1}"),
            null,
            500,
            1);

    assertThat(failed.error()).isEqualTo("You have exceeded your premium requests quota.");

    NormalizedTranscript recovered =
        CopilotTranscriptParser.parse(
            List.of(
                "{\"type\":\"session.error\",\"data\":{\"message\":\"transient error\"}}",
                "{\"type\":\"assistant.turn_end\"}",
                "{\"type\":\"result\",\"exitCode\":0}"),
            null,
            500,
            0);

    assertThat(recovered.error()).isNull();
  }
}
