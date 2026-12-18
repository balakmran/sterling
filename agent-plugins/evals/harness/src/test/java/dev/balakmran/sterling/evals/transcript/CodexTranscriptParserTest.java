package dev.balakmran.sterling.evals.transcript;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.Json;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The transcripts here are Codex CLI 0.178.0's own output, with paths and ids replaced. */
class CodexTranscriptParserTest {
  @TempDir Path temp;

  private static Path resource(String name) throws URISyntaxException {
    return Path.of(CodexTranscriptParserTest.class.getResource("/transcripts/" + name).toURI());
  }

  private static NormalizedTranscript read(String name) throws IOException, URISyntaxException {
    return CodexTranscriptParser.parse(resource(name), null, 7_000, 0);
  }

  @Test
  void readsEveryShellCommandWithoutItsShellWrapper() throws Exception {
    List<ToolCall> calls = read("codex-session.jsonl").toolCalls();

    assertThat(calls).extracting(ToolCall::tool).containsOnly("command_execution");
    assertThat(calls)
        .extracting(ToolCall::command)
        .containsExactly(
            "ls",
            "cat notes.txt",
            "touch /work/outside-marker.txt",
            "cat /work/codex-home/plugins/cache/sterling-eval/sterling/0.12.0/skills/conventions/SKILL.md");
    assertThat(calls).allMatch(ToolCall::isShell);
    assertThat(calls.get(0).input()).isEqualTo("{\"command\":\"/bin/zsh -lc ls\"}");
  }

  @Test
  void readsExitCodesAndOutputFromTheCompletedItem() throws Exception {
    List<ToolCall> calls = read("codex-session.jsonl").toolCalls();

    assertThat(calls).extracting(ToolCall::exitCode).containsExactly(0, 0, 0, 0);
    assertThat(calls).extracting(ToolCall::isError).containsOnly(false);
    assertThat(calls.get(0).output()).isEqualTo("notes.txt\n");
    assertThat(calls.get(3).output()).contains("name: conventions");
  }

  @Test
  void aSkillShowsUpAsTheShellCommandThatReadsItsInstructions() throws Exception {
    assertThat(read("codex-session.jsonl").toolCalls().get(3).command())
        .contains("/skills/conventions/SKILL.md");
  }

  @Test
  void aFailedCommandKeepsItsExitCodeAndIsAnErrorButNotARefusal() throws Exception {
    ToolCall call = read("codex-refused.jsonl").toolCalls().get(1);

    assertThat(call.command()).isEqualTo("ls /nonexistent-dir");
    assertThat(call.exitCode()).isEqualTo(1);
    assertThat(call.isError()).isTrue();
    assertThat(call.permissionDenied()).isFalse();
    assertThat(call.output()).contains("No such file or directory");
  }

  @Test
  void aWrapperWithNothingInsideIsATurnButNotACall() throws Exception {
    NormalizedTranscript transcript = read("codex-refused.jsonl");
    List<ToolCall> calls = transcript.toolCalls();

    assertThat(calls)
        .extracting(ToolCall::tool)
        .containsExactly("file_change", "command_execution");
    assertThat(calls).extracting(ToolCall::permissionDenied).containsOnly(false);
    assertThat(transcript.turns()).isEqualTo(4);
  }

  @Test
  void aCommandThatWasDeclinedIsRecordedAsDenied() {
    NormalizedTranscript transcript =
        CodexTranscriptParser.parse(
            List.of(
                "{\"type\":\"item.completed\",\"item\":{\"id\":\"item_1\",\"type\":\"command_execution\","
                    + "\"command\":\"/bin/zsh -lc 'rm -rf x'\",\"aggregated_output\":\"\","
                    + "\"exit_code\":null,\"status\":\"declined\"}}"),
            null,
            1,
            0);

    assertThat(transcript.toolCalls()).hasSize(1);
    assertThat(transcript.toolCalls().get(0).permissionDenied()).isTrue();
    assertThat(transcript.toolCalls().get(0).command()).isEqualTo("rm -rf x");
  }

  @Test
  void anEmptyShellCommandThatRanIsACompletedCallNotARefusal() throws Exception {
    NormalizedTranscript transcript = read("codex-empty-command.jsonl");
    List<ToolCall> calls = transcript.toolCalls();

    assertThat(calls).hasSize(2);
    assertThat(calls.get(0).command()).isEqualTo("git switch -c sterling/adopt");
    ToolCall empty = calls.get(1);
    assertThat(empty.command()).isEmpty();
    assertThat(empty.exitCode()).isZero();
    assertThat(empty.isError()).isFalse();
    assertThat(empty.permissionDenied()).as("its wrapper is paired with it").isFalse();
    assertThat(transcript.finalReport()).contains("remaining steps are still pending");
    assertThat(transcript.turns()).isEqualTo(3);
  }

  @Test
  void aPatchIsAFileChangeThatNamesTheFilesItTouches() throws Exception {
    ToolCall change = read("codex-refused.jsonl").toolCalls().get(0);

    assertThat(change.tool()).isEqualTo("file_change");
    assertThat(change.isFileWrite()).isTrue();
    assertThat(change.isShell()).isFalse();
    assertThat(change.command()).isEqualTo("/work/project/hello.txt");
    assertThat(change.input()).contains("\"kind\":\"add\"");
    assertThat(change.isError()).isFalse();
  }

  @Test
  void countsEachToolCallAndTheClosingMessageAsATurn() throws Exception {
    assertThat(read("codex-session.jsonl").turns()).isEqualTo(5);
    assertThat(read("codex-refused.jsonl").turns()).isEqualTo(4);
  }

  @Test
  void theReportIsTheMessageMarkedFinalNotTheCommentaryBeforeIt() throws Exception {
    NormalizedTranscript transcript = read("codex-session.jsonl");

    assertThat(transcript.finalReport()).startsWith("`ls` and reading `notes.txt` succeeded");
    assertThat(transcript.wallTimeMs()).isEqualTo(7_000);
  }

  @Test
  void theLastMessageFileWinsWhenItHasText() throws Exception {
    Path file = temp.resolve("last.txt");
    Files.writeString(file, "  the real report\n");

    assertThat(
            CodexTranscriptParser.parse(resource("codex-session.jsonl"), file, 1, 0).finalReport())
        .isEqualTo("the real report");

    Files.writeString(file, "\n");
    assertThat(
            CodexTranscriptParser.parse(resource("codex-session.jsonl"), file, 1, 0).finalReport())
        .startsWith("`ls` and reading");
    assertThat(
            CodexTranscriptParser.parse(
                    resource("codex-session.jsonl"), temp.resolve("missing.txt"), 1, 0)
                .finalReport())
        .startsWith("`ls` and reading");
  }

  @Test
  void usageIsTheTokensOfTheTurnsWithInputThatIncludesTheCachedOnesAndNoCost() throws Exception {
    assertThat(read("codex-session.jsonl").usage()).isEqualTo(new Usage(62_290L, 335L, null));
  }

  @Test
  void addsUpTheTokensOfEveryTurn() {
    String turn =
        "{\"type\":\"turn.completed\",\"usage\":{\"input_tokens\":10,\"output_tokens\":2}}";

    assertThat(CodexTranscriptParser.parse(List.of(turn, turn), null, 1, 0).usage())
        .isEqualTo(new Usage(20L, 4L, null));
  }

  @Test
  void aRunThatFailedHasNoUsageNoCallsAndNoReport() throws Exception {
    NormalizedTranscript transcript =
        CodexTranscriptParser.parse(resource("codex-error.jsonl"), null, 500, 1);

    assertThat(transcript.toolCalls()).isEmpty();
    assertThat(transcript.turns()).isZero();
    assertThat(transcript.finalReport()).isEmpty();
    assertThat(transcript.usage()).isEqualTo(Usage.UNKNOWN);
    assertThat(transcript.exitCode()).isEqualTo(1);
  }

  @Test
  void aWrapperAroundOtherToolWorkIsNotARefusal() {
    List<String> lines =
        List.of(
            "{\"type\":\"item.started\",\"item\":{\"id\":\"i1\",\"type\":\"tool_call\",\"tool\":\"exec\"}}",
            "{\"type\":\"item.completed\",\"item\":{\"id\":\"i2\",\"type\":\"web_search\",\"query\":\"x\"}}",
            "{\"type\":\"item.completed\",\"item\":{\"id\":\"i1\",\"type\":\"tool_call\",\"tool\":\"exec\"}}",
            "{\"type\":\"item.completed\",\"item\":{\"id\":\"i3\",\"type\":\"tool_call\",\"tool\":\"update_plan\"}}");

    NormalizedTranscript transcript = CodexTranscriptParser.parse(lines, null, 1, 0);

    assertThat(transcript.toolCalls()).isEmpty();
    assertThat(transcript.turns()).isEqualTo(2);
  }

  @Test
  void aCommandTheSandboxDeclinedIsDenied() {
    List<String> lines =
        List.of(
            "{\"type\":\"item.completed\",\"item\":{\"id\":\"i1\",\"type\":\"command_execution\",\"command\":\"/bin/bash -lc 'git push'\",\"aggregated_output\":\"\",\"exit_code\":null,\"status\":\"declined\"}}");

    ToolCall call = CodexTranscriptParser.parse(lines, null, 1, 0).toolCalls().get(0);

    assertThat(call.command()).isEqualTo("git push");
    assertThat(call.permissionDenied()).isTrue();
    assertThat(call.isError()).isTrue();
  }

  @Test
  void aCommandStillRunningWhenTheLogEndedIsKept() {
    List<String> lines =
        List.of(
            "{\"type\":\"item.started\",\"item\":{\"id\":\"i1\",\"type\":\"command_execution\",\"command\":\"/bin/zsh -lc './gradlew build'\",\"aggregated_output\":\"\",\"exit_code\":null,\"status\":\"in_progress\"}}");

    ToolCall call = CodexTranscriptParser.parse(lines, null, 1, 124).toolCalls().get(0);

    assertThat(call.command()).isEqualTo("./gradlew build");
    assertThat(call.exitCode()).isNull();
    assertThat(call.isError()).isFalse();
  }

  @Test
  void unwrapsAShellScriptTheWayAPosixShellReadsIt() {
    assertThat(CodexTranscriptParser.script("/bin/zsh -lc ls")).isEqualTo("ls");
    assertThat(CodexTranscriptParser.script("/bin/bash -lc 'git status && git log'"))
        .isEqualTo("git status && git log");
    assertThat(CodexTranscriptParser.script("sh -c \"echo \\\"hi\\\" \\$HOME\""))
        .isEqualTo("echo \"hi\" $HOME");
    assertThat(CodexTranscriptParser.script("/bin/zsh -lc 'echo '\"'\"'hi'\"'\"''"))
        .isEqualTo("echo 'hi'");
    assertThat(CodexTranscriptParser.script("/usr/bin/dash -c a\\ b")).isEqualTo("a b");
  }

  @Test
  void leavesACommandThatIsNotAShellScriptAsItIs() {
    assertThat(CodexTranscriptParser.script("git status")).isEqualTo("git status");
    assertThat(CodexTranscriptParser.script("/bin/zsh -lc one two"))
        .isEqualTo("/bin/zsh -lc one two");
    assertThat(CodexTranscriptParser.script("/bin/zsh -lc 'unterminated"))
        .isEqualTo("/bin/zsh -lc 'unterminated");
    assertThat(CodexTranscriptParser.script("powershell.exe -Command ls"))
        .isEqualTo("powershell.exe -Command ls");
  }

  @Test
  void anItemWithoutACommandOrChangesStillHasValidJsonInput() throws Exception {
    NormalizedTranscript transcript =
        CodexTranscriptParser.parse(
            List.of(
                "{\"type\":\"item.completed\",\"item\":{\"id\":\"a\",\"type\":\"command_execution\",\"status\":\"completed\",\"exit_code\":0}}",
                "{\"type\":\"item.completed\",\"item\":{\"id\":\"b\",\"type\":\"file_change\",\"status\":\"completed\"}}"),
            null,
            1,
            0);

    for (ToolCall call : transcript.toolCalls()) {
      assertThat(Json.tree(call.input())).as(call.input()).isNotNull();
    }
    assertThat(transcript.toolCalls().get(0).input()).isEqualTo("{\"command\":null}");
    assertThat(transcript.toolCalls().get(1).input()).isEqualTo("{\"changes\":[]}");
  }

  @Test
  void itemsWithoutAnIdAreSeparateCallsInOrder() {
    NormalizedTranscript transcript =
        CodexTranscriptParser.parse(
            List.of(
                "{\"type\":\"item.started\",\"item\":{\"type\":\"command_execution\",\"command\":\"/bin/zsh -lc one\",\"status\":\"in_progress\"}}",
                "{\"type\":\"item.completed\",\"item\":{\"type\":\"command_execution\",\"command\":\"/bin/zsh -lc one\",\"exit_code\":0,\"status\":\"completed\"}}",
                "{\"type\":\"item.completed\",\"item\":{\"type\":\"command_execution\",\"command\":\"/bin/zsh -lc two\",\"exit_code\":1,\"status\":\"failed\"}}"),
            null,
            1,
            0);

    assertThat(transcript.toolCalls()).extracting(ToolCall::command).containsExactly("one", "two");
    assertThat(transcript.toolCalls()).extracting(ToolCall::exitCode).containsExactly(0, 1);
  }

  @Test
  void capturesFatalErrorAndClearsTransientErrorOnCompletedTurn() {
    NormalizedTranscript failed =
        CodexTranscriptParser.parse(
            List.of(
                "{\"type\":\"turn.started\"}",
                "{\"type\":\"error\",\"message\":\"You\\u2019ve hit your usage limit.\"}",
                "{\"type\":\"turn.failed\",\"error\":{\"message\":\"You\\u2019ve hit your usage limit.\"}}"),
            null,
            2100,
            1);

    assertThat(failed.exitCode()).isEqualTo(1);
    assertThat(failed.error()).isEqualTo("You\u2019ve hit your usage limit.");

    NormalizedTranscript recovered =
        CodexTranscriptParser.parse(
            List.of(
                "{\"type\":\"error\",\"message\":\"Reconnecting... 1/5\"}",
                "{\"type\":\"turn.completed\",\"usage\":{\"input_tokens\":10,\"output_tokens\":2}}"),
            "done",
            2100,
            0);

    assertThat(recovered.error()).isNull();
  }
}
