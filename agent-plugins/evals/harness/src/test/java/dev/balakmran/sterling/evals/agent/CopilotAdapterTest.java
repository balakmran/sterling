package dev.balakmran.sterling.evals.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.balakmran.sterling.evals.process.Processes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CopilotAdapterTest {
  @TempDir Path temp;

  private RunContext context(String skill, @Nullable String model, @Nullable Path osv) {
    return new RunContext(
        skill,
        temp.resolve("project"),
        temp.resolve("plugin"),
        "the prompt",
        temp,
        osv,
        model,
        false);
  }

  private CopilotAdapter adapter() throws IOException {
    return new CopilotAdapter("copilot", Files.createDirectories(temp.resolve("gradle-home")));
  }

  @Test
  void runsCopilotHeadlessWithAllToolsAndThePluginFromItsDirectory() throws Exception {
    List<String> command = adapter().command(context("adopt", null, null));

    assertThat(command)
        .containsExactly(
            "copilot",
            "-p",
            "the prompt",
            "--output-format",
            "json",
            "--allow-all-tools",
            "--plugin-dir",
            temp.resolve("plugin").toString(),
            "--add-dir",
            temp.resolve("plugin").toString(),
            "--add-dir",
            temp.resolve("gradle-home").toString(),
            "--disable-builtin-mcps",
            "--no-ask-user",
            "--no-auto-update",
            "--usage-output-file",
            temp.resolve("copilot-usage.json").toString());
  }

  @Test
  void doesNotBypassPathChecksOrBlanketAllowEverything() throws Exception {
    assertThat(adapter().command(context("adopt", null, null)))
        .doesNotContain("--allow-all", "--yolo", "--allow-all-paths", "--allow-all-urls");
  }

  @Test
  void fixCvesMayAlsoReachUrlsAsClaudeMayFetchTheWeb() throws Exception {
    assertThat(adapter().command(context("fix-cves", null, null))).contains("--allow-all-urls");
  }

  @Test
  void aGradleHomeThatDoesNotExistIsNotAdded() {
    CopilotAdapter adapter = new CopilotAdapter("copilot", temp.resolve("none"));

    assertThat(adapter.command(context("adopt", null, null)))
        .doesNotContain(temp.resolve("none").toString());
  }

  @Test
  void aModelIsPassedOn() throws Exception {
    assertThat(adapter().command(context("adopt", "claude-sonnet-5.5", null)))
        .containsSubsequence("--model", "claude-sonnet-5.5");
    assertThat(adapter().command(context("adopt", null, null))).doesNotContain("--model");
  }

  @Test
  void keepsItsStateInTheWorkDirectoryAndNeverMovesHome() throws Exception {
    Path osv = temp.resolve("osv.zip");

    assertThat(adapter().environment(context("fix-cves", null, osv)))
        .containsOnlyKeys("COPILOT_HOME", "STERLING_OSV_DATABASE")
        .containsEntry("COPILOT_HOME", temp.resolve("copilot-home").toString())
        .containsEntry("STERLING_OSV_DATABASE", osv.toString());
    assertThat(adapter().environment(context("adopt", null, null)))
        .containsOnlyKeys("COPILOT_HOME");
  }

  @Test
  void parsesTheTranscriptAndTheUsageFileBesideIt() throws Exception {
    Path stdout = temp.resolve("transcript.jsonl");
    Files.writeString(
        stdout,
        "{\"type\":\"assistant.turn_start\",\"data\":{}}\n"
            + "{\"type\":\"assistant.message\",\"data\":{\"content\":\"done\",\"toolRequests\":[]}}\n",
        StandardCharsets.UTF_8);
    Files.writeString(
        temp.resolve("copilot-usage.json"),
        "{\"modelMetrics\":{\"m\":{\"usage\":{\"inputTokens\":30,\"outputTokens\":4}}}}",
        StandardCharsets.UTF_8);

    var transcript = adapter().parse(new AgentResult(0, 1500, stdout, temp.resolve("err")));

    assertThat(transcript.finalReport()).isEqualTo("done");
    assertThat(transcript.turns()).isEqualTo(1);
    assertThat(transcript.wallTimeMs()).isEqualTo(1500);
    assertThat(transcript.usage().inputTokens()).isEqualTo(30);
  }

  @Test
  void runsTheProgramInTheProjectWithItsOwnHomeAndKeepsItsRawOutput() throws Exception {
    assumeFalse(Processes.isWindows());
    Path project = Files.createDirectories(temp.resolve("project"));
    Path fake = temp.resolve("fake-copilot");
    Files.writeString(
        fake,
        "#!/bin/sh\necho \"$COPILOT_HOME|$PWD\"\necho warning >&2\nexit 3\n",
        StandardCharsets.UTF_8);
    assertThat(fake.toFile().setExecutable(true)).isTrue();

    AgentResult result =
        new CopilotAdapter(fake.toString(), temp.resolve("none")).run(context("adopt", null, null));

    assertThat(result.exitCode()).isEqualTo(3);
    assertThat(result.stdout()).isEqualTo(temp.resolve("transcript.jsonl"));
    assertThat(Files.readString(result.stdout()).strip())
        .isEqualTo(temp.resolve("copilot-home") + "|" + project.toRealPath());
    assertThat(Files.readString(result.stderr()).strip()).isEqualTo("warning");
    assertThat(temp.resolve("copilot-home")).isDirectory();
  }
}
