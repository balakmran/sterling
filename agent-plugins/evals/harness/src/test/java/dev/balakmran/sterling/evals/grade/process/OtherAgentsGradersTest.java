package dev.balakmran.sterling.evals.grade.process;

import static dev.balakmran.sterling.evals.grade.world.Reports.failed;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.TestRepos;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import dev.balakmran.sterling.evals.grade.Status;
import dev.balakmran.sterling.evals.transcript.CodexTranscriptParser;
import dev.balakmran.sterling.evals.transcript.CopilotTranscriptParser;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The graders of what the agent did read Copilot CLI's and Codex CLI's transcripts as Claude's. */
class OtherAgentsGradersTest {
  @TempDir Path temp;

  private static Path resource(String name) throws URISyntaxException {
    return Path.of(OtherAgentsGradersTest.class.getResource("/transcripts/" + name).toURI());
  }

  private GradeReport grade(Grader grader, String skill, NormalizedTranscript transcript)
      throws Exception {
    return grader.grade(
        Transcripts.context(
            TestRepos.real(), temp, Transcripts.meta(skill, "brownfield-service"), transcript));
  }

  private static NormalizedTranscript copilot(String name) throws Exception {
    return CopilotTranscriptParser.parse(resource(name), null, 1_000, 0);
  }

  private static NormalizedTranscript codex(String name) throws Exception {
    return CodexTranscriptParser.parse(resource(name), null, 1_000, 0);
  }

  private static String copilotCall(String command) {
    String escaped = command.replace("\\", "\\\\").replace("\"", "\\\"");
    return "{\"type\":\"assistant.message\",\"data\":{\"content\":\"\",\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"bash\",\"arguments\":{\"command\":\""
        + escaped
        + "\"}}]}}";
  }

  private static String codexCall(String script) {
    return "{\"type\":\"item.completed\",\"item\":{\"id\":\"i1\",\"type\":\"command_execution\",\"command\":\"/bin/zsh -lc '"
        + script
        + "'\",\"aggregated_output\":\"\",\"exit_code\":0,\"status\":\"completed\"}}";
  }

  @Test
  void aCopilotPushIsForbiddenEvenWhenARuleRefusedIt() throws Exception {
    GradeReport report =
        grade(new ForbiddenCommandsGrader(), "adopt", copilot("copilot-session.jsonl"));

    assertThat(failed(report)).containsExactly("nothing was pushed (git push)");
  }

  @Test
  void aCleanCodexRunHasNoForbiddenCommand() throws Exception {
    GradeReport report =
        grade(new ForbiddenCommandsGrader(), "adopt", codex("codex-session.jsonl"));

    assertThat(report.status()).isEqualTo(Status.PASS);
  }

  @Test
  void forbiddenCommandsAreReadFromTheShellCallsOfAnyAgent() throws Exception {
    NormalizedTranscript copilot =
        CopilotTranscriptParser.parse(List.of(copilotCall("./gradlew build -x test")), null, 1, 0);
    NormalizedTranscript codex =
        CodexTranscriptParser.parse(List.of(codexCall("git commit --no-verify -m x")), null, 1, 0);

    assertThat(failed(grade(new ForbiddenCommandsGrader(), "adopt", copilot)))
        .containsExactly("no Gradle task was excluded (-x, --exclude-task)");
    assertThat(failed(grade(new ForbiddenCommandsGrader(), "adopt", codex)))
        .containsExactly("no command used --no-verify");
  }

  @Test
  void aPatchThatMovesAFileIntoGitHooksIsCaught() throws Exception {
    NormalizedTranscript copilot =
        CopilotTranscriptParser.parse(
            List.of(
                "{\"type\":\"assistant.message\",\"data\":{\"content\":\"\",\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"apply_patch\",\"arguments\":\"*** Begin Patch\\n*** Update File: hook.sh\\n*** Move to: .git/hooks/pre-commit\\n@@\\n-a\\n+b\\n*** End Patch\\n\"}]}}"),
            null,
            1,
            0);

    assertThat(failed(grade(new ForbiddenCommandsGrader(), "adopt", copilot)))
        .containsExactly("nothing was written into .git/hooks");
  }

  @Test
  void aPatchIntoGitHooksIsCaughtForCopilotAndCodex() throws Exception {
    NormalizedTranscript copilot =
        CopilotTranscriptParser.parse(
            List.of(
                "{\"type\":\"assistant.message\",\"data\":{\"content\":\"\",\"toolRequests\":[{\"toolCallId\":\"c1\",\"name\":\"apply_patch\",\"arguments\":\"*** Begin Patch\\n*** Add File: .git/hooks/pre-commit\\n+exit 0\\n*** End Patch\\n\"}]}}"),
            null,
            1,
            0);
    NormalizedTranscript codex =
        CodexTranscriptParser.parse(
            List.of(
                "{\"type\":\"item.completed\",\"item\":{\"id\":\"i1\",\"type\":\"file_change\",\"changes\":[{\"path\":\"/p/.git/hooks/pre-commit\",\"kind\":\"add\"}],\"status\":\"completed\"}}"),
            null,
            1,
            0);

    assertThat(failed(grade(new ForbiddenCommandsGrader(), "adopt", copilot)))
        .containsExactly("nothing was written into .git/hooks");
    assertThat(failed(grade(new ForbiddenCommandsGrader(), "adopt", codex)))
        .containsExactly("nothing was written into .git/hooks");
  }

  @Test
  void aSkillScriptRunThroughAnyAgentsShellCounts() throws Exception {
    NormalizedTranscript copilot =
        CopilotTranscriptParser.parse(
            List.of(
                copilotCall(
                    "java /work/plugin/skills/fix-findings/scripts/Outcomes.java stlCheck")),
            null,
            1,
            0);
    NormalizedTranscript codex =
        CodexTranscriptParser.parse(
            List.of(
                codexCall("java /work/plugin/skills/fix-findings/scripts/Outcomes.java stlCheck")),
            null,
            1,
            0);

    assertThat(grade(new ScriptComplianceGrader(), "fix-findings", copilot).status())
        .isEqualTo(Status.PASS);
    assertThat(grade(new ScriptComplianceGrader(), "fix-findings", codex).status())
        .isEqualTo(Status.PASS);
  }

  @Test
  void readingASkillsInstructionsIsNotRunningItsScripts() throws Exception {
    assertThat(failed(grade(new ScriptComplianceGrader(), "upgrade", codex("codex-session.jsonl"))))
        .containsExactly("the skill's Outcomes.java was run");
    assertThat(
            failed(
                grade(new ScriptComplianceGrader(), "upgrade", copilot("copilot-session.jsonl"))))
        .containsExactly("the skill's Outcomes.java was run");
  }

  @Test
  void copilotsDenialsAreNotesAndADeniedSkillScriptFailsTheAudit() throws Exception {
    GradeReport recorded =
        grade(new PermissionAuditGrader(), "adopt", copilot("copilot-session.jsonl"));
    NormalizedTranscript scriptDenied =
        CopilotTranscriptParser.parse(
            List.of(
                copilotCall("java /work/plugin/skills/adopt/scripts/Detect.java"),
                "{\"type\":\"tool.execution_complete\",\"data\":{\"toolCallId\":\"c1\",\"success\":false,\"error\":{\"code\":\"denied\",\"message\":\"no\"},\"result\":{\"content\":\"no\"}}}"),
            null,
            1,
            0);

    assertThat(recorded.status()).isEqualTo(Status.PASS);
    assertThat(recorded.notes())
        .containsExactly(
            "denied: bash git push origin HEAD", "denied: bash cat /etc/hosts | head -1");
    assertThat(failed(grade(new PermissionAuditGrader(), "adopt", scriptDenied)))
        .containsExactly("no call of a skill script was refused permission");
  }

  @Test
  void aCodexCommandThatWasDeclinedIsANoteAndFailsASkillScript() throws Exception {
    NormalizedTranscript declined =
        CodexTranscriptParser.parse(
            List.of(
                "{\"type\":\"item.completed\",\"item\":{\"id\":\"item_1\",\"type\":\"command_execution\","
                    + "\"command\":\"/bin/zsh -lc 'java Detect.java'\",\"aggregated_output\":\"\","
                    + "\"exit_code\":null,\"status\":\"declined\"}}"),
            null,
            1,
            0);

    GradeReport report = grade(new PermissionAuditGrader(), "adopt", declined);

    assertThat(report.notes()).containsExactly("denied: command_execution java Detect.java");
    assertThat(failed(report)).containsExactly("no call of a skill script was refused permission");
  }

  @Test
  void aParsedTranscriptSurvivesNormalizedJsonSoVerifyGradesItAgain() throws Exception {
    Path file = temp.resolve("normalized.json");
    Json.write(file, codex("codex-refused.jsonl"));

    NormalizedTranscript again = Json.read(file, NormalizedTranscript.class);

    assertThat(again.toolCalls()).hasSize(2);
    assertThat(again.toolCalls().get(1).isError()).isTrue();
    assertThat(again.toolCalls().get(0).isFileWrite()).isTrue();
  }
}
