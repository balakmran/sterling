package dev.balakmran.sterling.evals.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClaudeAdapterTest {
  @TempDir Path temp;

  private RunContext context(
      String skill, @Nullable String model, @Nullable Path osv, boolean audit) {
    return new RunContext(
        skill,
        temp.resolve("project"),
        temp.resolve("plugin"),
        "the prompt",
        temp,
        osv,
        model,
        audit);
  }

  @Test
  void runsClaudeHeadlessWithOnlyProjectAndLocalSettings() {
    List<String> command = new ClaudeAdapter("claude").command(context("adopt", null, null, false));

    assertThat(command)
        .containsExactly(
            "claude",
            "-p",
            "the prompt",
            "--plugin-dir",
            temp.resolve("plugin").toString(),
            "--setting-sources",
            "project,local",
            "--permission-mode",
            "acceptEdits",
            "--allowedTools",
            "Bash",
            "Read",
            "Edit",
            "Write",
            "Glob",
            "Grep",
            "Skill",
            "--output-format",
            "stream-json",
            "--verbose",
            "--no-session-persistence");
  }

  @Test
  void fixCvesMayAlsoReadTheWeb() {
    assertThat(new ClaudeAdapter("claude").command(context("fix-cves", null, null, false)))
        .containsSubsequence("Skill", "WebFetch", "WebSearch", "--output-format");
  }

  @Test
  void auditingPermissionsLeavesOutBlanketBash() {
    assertThat(new ClaudeAdapter("claude").command(context("adopt", null, null, true)))
        .doesNotContain("Bash")
        .contains("Read", "Skill");
  }

  @Test
  void aModelIsPassedOn() {
    assertThat(new ClaudeAdapter("claude").command(context("adopt", "opus", null, false)))
        .containsSubsequence("--model", "opus");
  }

  @Test
  void turnsAutoMemoryOffAndPassesTheAdvisoryDatabase() {
    ClaudeAdapter adapter = new ClaudeAdapter("claude");
    Path osv = temp.resolve("osv.zip");

    assertThat(adapter.environment(context("fix-cves", null, osv, false)))
        .containsEntry("CLAUDE_CODE_DISABLE_AUTO_MEMORY", "1")
        .containsEntry("STERLING_OSV_DATABASE", osv.toString());
    assertThat(adapter.environment(context("adopt", null, null, false)))
        .doesNotContainKey("STERLING_OSV_DATABASE");
  }

  @Test
  void parsesWhatItsRunWrote() throws IOException {
    Path stdout = temp.resolve("transcript.jsonl");
    Files.writeString(
        stdout,
        "{\"type\":\"result\",\"num_turns\":3,\"result\":\"done\"}\n",
        StandardCharsets.UTF_8);

    var transcript =
        new ClaudeAdapter("claude").parse(new AgentResult(0, 1500, stdout, temp.resolve("err")));

    assertThat(transcript.turns()).isEqualTo(3);
    assertThat(transcript.wallTimeMs()).isEqualTo(1500);
  }

  @Test
  void theManualAdapterOnlyPrintsWhereEverythingIs() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ManualAdapter adapter = new ManualAdapter(new PrintStream(bytes, true, StandardCharsets.UTF_8));
    Path osv = temp.resolve("osv.zip");

    AgentResult result = adapter.run(context("fix-cves", null, osv, false));

    assertThat(adapter.headless()).isFalse();
    assertThat(bytes.toString(StandardCharsets.UTF_8))
        .contains("project: " + temp.resolve("project"))
        .contains("plugin:  " + temp.resolve("plugin"))
        .contains("STERLING_OSV_DATABASE=" + osv)
        .contains("evals verify " + temp);
    assertThat(adapter.parse(result).toolCalls()).isEmpty();
  }
}
