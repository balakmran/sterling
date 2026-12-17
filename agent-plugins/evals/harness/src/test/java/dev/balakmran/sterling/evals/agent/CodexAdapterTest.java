package dev.balakmran.sterling.evals.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.process.Processes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodexAdapterTest {
  @TempDir Path temp;

  private Path work() throws IOException {
    return Files.createDirectories(temp.resolve("work"));
  }

  private RunContext context(@Nullable String model, @Nullable Path osv) throws IOException {
    Path plugin = temp.resolve("plugin");
    if (!Files.exists(plugin)) {
      Files.createDirectories(plugin.resolve(".codex-plugin"));
      Files.writeString(plugin.resolve(".codex-plugin/plugin.json"), "{\"name\":\"sterling\"}");
      Files.createDirectories(plugin.resolve("skills/adopt"));
      Files.writeString(plugin.resolve("skills/adopt/SKILL.md"), "adopt");
      Files.writeString(plugin.resolve("skills/.DS_Store"), "junk");
    }
    return new RunContext(
        "adopt", work().resolve("project"), plugin, "the prompt", work(), osv, model, false);
  }

  private CodexAdapter adapter(String executable, boolean apiKey) throws IOException {
    return new CodexAdapter(
        executable,
        Files.createDirectories(temp.resolve("gradle-home")),
        Files.createDirectories(temp.resolve("user-codex")),
        temp.resolve("user-skills"),
        apiKey);
  }

  private void signIn(String content) throws IOException {
    Files.createDirectories(temp.resolve("user-codex"));
    Files.writeString(temp.resolve("user-codex/auth.json"), content, StandardCharsets.UTF_8);
  }

  @Test
  void runsExecInTheWorkspaceWriteSandboxAndNeverBypassesIt() throws Exception {
    List<String> command = adapter("codex", false).command(context(null, null));

    assertThat(command)
        .containsExactly(
            "codex",
            "exec",
            "--json",
            "--ephemeral",
            "-C",
            work().resolve("project").toString(),
            "--sandbox",
            "workspace-write",
            "--add-dir",
            work().resolve("project/.git").toString(),
            "--add-dir",
            work().toString(),
            "--add-dir",
            temp.resolve("gradle-home").toString(),
            "--output-last-message",
            work().resolve("codex-last-message.txt").toString(),
            "--model",
            "gpt-5.6-terra",
            "the prompt");
    assertThat(command)
        .doesNotContain("--dangerously-bypass-approvals-and-sandbox", "danger-full-access");
  }

  @Test
  void aModelIsPassedOnBeforeThePrompt() throws Exception {
    List<String> command = adapter("codex", false).command(context("gpt-x", null));

    assertThat(command).containsSubsequence("--model", "gpt-x", "the prompt");
    assertThat(command).doesNotContain(CodexAdapter.DEFAULT_MODEL);
    assertThat(adapter("codex", false).defaultModel()).isEqualTo(CodexAdapter.DEFAULT_MODEL);
    assertThat(command.get(command.size() - 1)).isEqualTo("the prompt");
  }

  @Test
  void aGradleHomeThatDoesNotExistYetIsCreatedAndAddedSoTheAgentCanWriteIt() throws Exception {
    Path none = temp.resolve("none");
    CodexAdapter adapter =
        new CodexAdapter(
            "codex", none, temp.resolve("user-codex"), temp.resolve("user-skills"), true);

    assertThat(adapter.command(context(null, null)))
        .containsSubsequence("--add-dir", none.toString());
    adapter.prepare(context(null, null));

    assertThat(none).isDirectory();
  }

  @Test
  void keepsItsStateInTheWorkDirectoryAndNeverMovesHome() throws Exception {
    Path osv = temp.resolve("osv.zip");

    assertThat(adapter("codex", false).environment(context(null, osv)))
        .containsOnlyKeys("CODEX_HOME", "STERLING_OSV_DATABASE")
        .containsEntry("CODEX_HOME", work().resolve(".codex").toString())
        .containsEntry("STERLING_OSV_DATABASE", osv.toString());
    assertThat(adapter("codex", false).environment(context(null, null)))
        .containsOnlyKeys("CODEX_HOME");
  }

  @Test
  void theConfigLetsTheSandboxDecideAndPinsTheReasoningEffort() throws Exception {
    adapter("codex", true).prepare(context(null, null));

    String config = Files.readString(work().resolve(".codex/config.toml"));
    assertThat(config)
        .contains("approval_policy = \"never\"", "model_reasoning_effort = \"medium\"");
    // Top-level keys have to come before the first table.
    assertThat(config.indexOf("approval_policy"))
        .isLessThan(config.indexOf("[sandbox_workspace_write]"));
    assertThat(config).doesNotContain("skills.config");
    assertThat(adapter("codex", true).command(context(null, null)))
        .doesNotContain("--dangerously-bypass-approvals-and-sandbox");
  }

  @Test
  void theConfigTurnsOffEveryUserLevelSkill() throws Exception {
    Path rex = Files.createDirectories(temp.resolve("user-skills/rex"));
    Files.writeString(rex.resolve("SKILL.md"), "rex");
    Files.writeString(rex.resolve("notes.md"), "not a skill");
    Path deep = Files.createDirectories(temp.resolve("user-skills/group/other"));
    Files.writeString(deep.resolve("SKILL.md"), "other");
    adapter("codex", true).prepare(context(null, null));

    String config = Files.readString(work().resolve(".codex/config.toml"));
    assertThat(config)
        .contains(
            "path = " + CodexAdapter.tomlString(rex.toRealPath().resolve("SKILL.md").toString()))
        .contains(
            "path = " + CodexAdapter.tomlString(deep.toRealPath().resolve("SKILL.md").toString()))
        .doesNotContain("notes.md");
    // One entry per skill and per path it can be found by, each switched off.
    int entries = config.split("\\[\\[skills.config\\]\\]", -1).length - 1;
    assertThat(entries).isGreaterThanOrEqualTo(2);
    assertThat(config.split("enabled = false", -1).length - 1).isEqualTo(entries);
    assertThat(Files.readString(rex.resolve("SKILL.md"))).isEqualTo("rex");
  }

  @Test
  void aLinkedSkillsDirectoryIsTurnedOffByBothItsPaths() throws Exception {
    assumeFalse(Processes.isWindows(), "creating a link needs a privilege there");
    Path real = Files.createDirectories(temp.resolve("elsewhere/rex"));
    Files.writeString(real.resolve("SKILL.md"), "rex");
    Files.createDirectories(temp.resolve("user-skills"));
    Files.createSymbolicLink(temp.resolve("user-skills/rex"), real);
    adapter("codex", true).prepare(context(null, null));

    assertThat(work().resolve(".codex/config.toml"))
        .content()
        .contains(
            CodexAdapter.tomlString(
                temp.resolve("user-skills/rex/SKILL.md").toAbsolutePath().normalize().toString()))
        .contains(CodexAdapter.tomlString(real.toRealPath().resolve("SKILL.md").toString()));
  }

  @Test
  void whatCantBeReadInTheUsersSkillsIsSkippedNotAReasonToFail() throws Exception {
    assumeFalse(Processes.isWindows(), "links and permissions differ there");
    Path skills = Files.createDirectories(temp.resolve("user-skills"));
    Path rex = Files.createDirectories(skills.resolve("rex"));
    Files.writeString(rex.resolve("SKILL.md"), "rex");
    Files.createSymbolicLink(skills.resolve("broken"), temp.resolve("nowhere"));
    Files.createSymbolicLink(rex.resolve("loop"), skills);
    Path locked = Files.createDirectories(skills.resolve("locked"));
    Files.writeString(locked.resolve("SKILL.md"), "locked");
    Files.setPosixFilePermissions(locked, Set.of());
    try {
      adapter("codex", true).prepare(context(null, null));
    } finally {
      Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
    }

    assertThat(work().resolve(".codex/config.toml"))
        .content()
        .contains(CodexAdapter.tomlString(rex.toRealPath().resolve("SKILL.md").toString()));
  }

  @Test
  void aTomlStringEscapesBackslashesAndQuotes() {
    assertThat(CodexAdapter.tomlString("C:\\Users\\me\\a \"b\""))
        .isEqualTo("\"C:\\\\Users\\\\me\\\\a \\\"b\\\"\"");
  }

  @Test
  void theHomeIsADotCodexDirectoryTheSandboxKeepsReadOnly() throws Exception {
    assertThat(adapter("codex", true).environment(context(null, null)))
        .containsEntry("CODEX_HOME", work().resolve(".codex").toString());
    assertThat(work().resolve(".codex").getFileName()).hasToString(".codex");
    assertThat(adapter("codex", true).installCommands(context(null, null)).get(0))
        .contains(work().resolve(".codex/marketplace").toString());
  }

  @Test
  void installsThePluginFromAMarketplaceMadeForTheRun() throws Exception {
    assertThat(adapter("codex", false).installCommands(context(null, null)))
        .containsExactly(
            List.of(
                "codex",
                "plugin",
                "marketplace",
                "add",
                work().resolve(".codex/marketplace").toString()),
            List.of("codex", "plugin", "add", "sterling@sterling-eval"));
  }

  @Test
  void prepareWritesTheConfigTheMarketplaceAndACopyOfThePlugin() throws Exception {
    adapter("codex", true).prepare(context(null, null));

    assertThat(work().resolve(".codex/config.toml"))
        .content()
        .contains("[sandbox_workspace_write]", "network_access = true");
    Path marketplace = work().resolve(".codex/marketplace");
    var offered =
        Json.tree(Files.readString(marketplace.resolve(".agents/plugins/marketplace.json")));
    assertThat(offered.path("name").asString()).isEqualTo("sterling-eval");
    assertThat(offered.path("plugins")).hasSize(1);
    var plugin = offered.path("plugins").get(0);
    assertThat(plugin.path("name").asString()).isEqualTo("sterling");
    assertThat(plugin.path("source").path("source").asString()).isEqualTo("local");
    assertThat(plugin.path("source").path("path").asString()).isEqualTo("./plugins/sterling");
    assertThat(marketplace.resolve("plugins/sterling/.codex-plugin/plugin.json")).isRegularFile();
    assertThat(marketplace.resolve("plugins/sterling/skills/adopt/SKILL.md")).isRegularFile();
    assertThat(marketplace.resolve("plugins/sterling/skills/.DS_Store")).doesNotExist();
  }

  @Test
  void theRunGetsACopyOfTheUsersSignInOwnerReadableOnly() throws Exception {
    signIn("{\"tokens\":\"original\"}");

    var auth = Objects.requireNonNull(adapter("codex", false).prepare(context(null, null)));

    Path copy = work().resolve(".codex/auth.json");
    assertThat(auth).isNotNull();
    assertThat(copy).content().isEqualTo("{\"tokens\":\"original\"}");
    if (!Processes.isWindows()) {
      assertThat(Files.getPosixFilePermissions(copy))
          .map(Object::toString)
          .containsExactlyInAnyOrder("OWNER_READ", "OWNER_WRITE");
    }
  }

  @Test
  void anApiKeyInTheEnvironmentMeansNoCopyOfTheSignIn() throws Exception {
    signIn("{\"tokens\":\"original\"}");

    assertThat(adapter("codex", true).prepare(context(null, null))).isNull();
    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }

  @Test
  void aUserWhoIsNotSignedInGetsNoCopy() throws Exception {
    assertThat(adapter("codex", false).prepare(context(null, null))).isNull();
    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }

  @Test
  void aSignInCodexRefreshedIsHandedBackAndTheCopyDeleted() throws Exception {
    signIn("{\"tokens\":\"old\"}");
    var auth = Objects.requireNonNull(adapter("codex", false).prepare(context(null, null)));
    Files.writeString(work().resolve(".codex/auth.json"), "{\"tokens\":\"new\",\"more\":1}");

    auth.finish();

    assertThat(temp.resolve("user-codex/auth.json"))
        .content()
        .isEqualTo("{\"tokens\":\"new\",\"more\":1}");
    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }

  @Test
  void anUntouchedSignInIsLeftAloneAndTheCopyDeleted() throws Exception {
    signIn("{\"tokens\":\"old\"}");
    var auth = Objects.requireNonNull(adapter("codex", false).prepare(context(null, null)));

    auth.finish();

    assertThat(temp.resolve("user-codex/auth.json")).content().isEqualTo("{\"tokens\":\"old\"}");
    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }

  @Test
  void aSignInSomethingElseChangedMeanwhileIsNotOverwritten() throws Exception {
    signIn("{\"tokens\":\"old\"}");
    var auth = Objects.requireNonNull(adapter("codex", false).prepare(context(null, null)));
    Files.writeString(work().resolve(".codex/auth.json"), "{\"tokens\":\"here\"}");
    signIn("{\"tokens\":\"elsewhere\"}");

    auth.finish();

    assertThat(temp.resolve("user-codex/auth.json"))
        .content()
        .isEqualTo("{\"tokens\":\"elsewhere\"}");
    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }

  @Test
  void aCopyThatNoLongerLooksLikeASignInIsNeverHandedBack() throws Exception {
    for (String changed : List.of("hacked", "[]", "{\"other\":1}", "")) {
      signIn("{\"tokens\":\"old\"}");
      var auth = Objects.requireNonNull(adapter("codex", false).prepare(context(null, null)));
      Files.writeString(work().resolve(".codex/auth.json"), changed);

      auth.finish();

      assertThat(temp.resolve("user-codex/auth.json"))
          .as("after '%s'", changed)
          .content()
          .isEqualTo("{\"tokens\":\"old\"}");
      assertThat(work().resolve(".codex/auth.json")).doesNotExist();
    }
  }

  @Test
  void theCopyIsDeletedEvenWhenTheOriginalCantBeRead() throws Exception {
    assumeFalse(Processes.isWindows(), "a directory can't stand in for a file there the same way");
    signIn("{\"tokens\":\"old\"}");
    var auth = Objects.requireNonNull(adapter("codex", false).prepare(context(null, null)));
    Files.writeString(work().resolve(".codex/auth.json"), "{\"tokens\":\"new\"}");
    Path original = temp.resolve("user-codex/auth.json");
    Files.delete(original);
    Files.createDirectory(original);

    auth.finish();

    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }

  @Test
  void aCopyLeftByEarlierRunsIsReplacedByAOwnerOnlyOne() throws Exception {
    assumeFalse(Processes.isWindows(), "there are no owner-only permission bits there");
    signIn("{\"tokens\":\"old\"}");
    Path copy = work().resolve(".codex/auth.json");
    Files.createDirectories(copy.getParent());
    Files.writeString(copy, "stale");
    Files.setPosixFilePermissions(copy, PosixFilePermissions.fromString("rw-r--r--"));

    adapter("codex", false).prepare(context(null, null));

    assertThat(copy).content().isEqualTo("{\"tokens\":\"old\"}");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(copy)))
        .isEqualTo("rw-------");
  }

  @Test
  void usesCodexHomeWhenSetAndOtherwiseDotCodex() {
    assertThat(CodexAdapter.userHome("/x/codex", "/home/u")).isEqualTo(Path.of("/x/codex"));
    assertThat(CodexAdapter.userHome(null, "/home/u")).isEqualTo(Path.of("/home/u", ".codex"));
    assertThat(CodexAdapter.userHome(" ", "/home/u")).isEqualTo(Path.of("/home/u", ".codex"));
  }

  @Test
  void parsesTheTranscriptAndTheLastMessageBesideIt() throws Exception {
    Path stdout = work().resolve("transcript.jsonl");
    Files.writeString(
        stdout,
        "{\"type\":\"item.completed\",\"item\":{\"id\":\"i\",\"type\":\"agent_message\",\"text\":\"streamed\",\"phase\":\"final_answer\"}}\n",
        StandardCharsets.UTF_8);
    Files.writeString(work().resolve("codex-last-message.txt"), "from the file\n");

    var transcript =
        adapter("codex", false).parse(new AgentResult(0, 900, stdout, work().resolve("e")));

    assertThat(transcript.finalReport()).isEqualTo("from the file");
    assertThat(transcript.wallTimeMs()).isEqualTo(900);
  }

  // A script that stands in for codex, so nothing real is started.
  private Path fakeCodex(String pluginExit) throws IOException {
    Path log = temp.resolve("calls.log");
    Path fake = temp.resolve("fake-codex");
    Files.writeString(
        fake,
        """
        #!/bin/sh
        echo "$CODEX_HOME|$PWD|$*" >> "%s"
        case "$1" in
          plugin) [ "%s" = 0 ] || { echo 'no such marketplace' >&2; exit %s; }; exit 0 ;;
          exec) printf '{"type":"turn.started"}\\n'; echo 'last' > "%s"
                echo '{"tokens":"refreshed"}' > "$CODEX_HOME/auth.json"; exit 0 ;;
        esac
        """
            .formatted(log, pluginExit, pluginExit, work().resolve("codex-last-message.txt")),
        StandardCharsets.UTF_8);
    assertThat(fake.toFile().setExecutable(true)).isTrue();
    return fake;
  }

  @Test
  void runInstallsThePluginThenRunsExecAndHandsBackARefreshedSignIn() throws Exception {
    assumeFalse(Processes.isWindows());
    signIn("{\"tokens\":\"old\"}");
    Path project = Files.createDirectories(work().resolve("project"));

    AgentResult result = adapter(fakeCodex("0").toString(), false).run(context(null, null));

    List<String> calls = Files.readAllLines(temp.resolve("calls.log"));
    String home = work().resolve(".codex").toString();
    assertThat(calls).hasSize(3);
    assertThat(calls.get(0))
        .isEqualTo(
            home
                + "|"
                + project.toRealPath()
                + "|plugin marketplace add "
                + work().resolve(".codex/marketplace"));
    assertThat(calls.get(1)).endsWith("|plugin add sterling@sterling-eval");
    assertThat(calls.get(2)).contains("|exec --json --ephemeral -C ");
    assertThat(result.exitCode()).isZero();
    assertThat(Files.readString(result.stdout())).contains("turn.started");
    assertThat(temp.resolve("user-codex/auth.json"))
        .content()
        .isEqualToIgnoringNewLines("{\"tokens\":\"refreshed\"}");
    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }

  @Test
  void aFailedInstallStopsTheRunWithWhatCodexSaidAndDeletesTheCopy() throws Exception {
    assumeFalse(Processes.isWindows());
    signIn("{\"tokens\":\"old\"}");
    Files.createDirectories(work().resolve("project"));
    CodexAdapter adapter = adapter(fakeCodex("3").toString(), false);
    RunContext context = context(null, null);

    assertThatThrownBy(() -> adapter.run(context))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("'plugin marketplace add")
        .hasMessageContaining("exit code 3")
        .hasMessageContaining("no such marketplace");
    assertThat(Files.readAllLines(temp.resolve("calls.log"))).hasSize(1);
    assertThat(temp.resolve("user-codex/auth.json")).content().isEqualTo("{\"tokens\":\"old\"}");
    assertThat(work().resolve(".codex/auth.json")).doesNotExist();
  }
}
