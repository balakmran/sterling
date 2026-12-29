package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class CliTest {
  private static RunOptions run(String... args) {
    return ((Command.Run) Cli.parse(List.of(args))).options();
  }

  private static void rejects(String message, String... args) {
    assertThatThrownBy(() -> Cli.parse(List.of(args)))
        .isInstanceOf(UsageException.class)
        .hasMessageContaining(message);
  }

  @Test
  void runTakesAnAgentASkillAndAFixtureAndDefaultsTheRest() {
    RunOptions options = run("run", "claude", "adopt", "brownfield-service");

    assertThat(options)
        .isEqualTo(
            new RunOptions(
                new CommonOptions("claude", false, null, null, false, 1, null, false, null),
                "adopt",
                "brownfield-service",
                "google",
                null,
                false));
  }

  @Test
  void runReadsEveryOption() {
    RunOptions options =
        run(
            "run",
            "claude",
            "fix-cves",
            "vulnerable-service",
            "--style",
            "AOSP",
            "--profile",
            "Strict",
            "--published",
            "--sterling-version",
            "1.2.3",
            "--model",
            "opus",
            "--keep",
            "--trials",
            "3",
            "--out",
            "scorecards",
            "--audit-permissions",
            "--repo",
            "/sterling");

    assertThat(options.style()).isEqualTo("aosp");
    assertThat(options.profile()).isEqualTo("strict");
    assertThat(options.common().published()).isTrue();
    assertThat(options.common().version()).isEqualTo("1.2.3");
    assertThat(options.common().model()).isEqualTo("opus");
    assertThat(options.common().keep()).isTrue();
    assertThat(options.prepareOnly()).isFalse();
    assertThat(options.common().trials()).isEqualTo(3);
    assertThat(options.common().out()).isEqualTo(Path.of("scorecards"));
    assertThat(options.common().auditPermissions()).isTrue();
    assertThat(options.common().repo()).isEqualTo(Path.of("/sterling"));
  }

  @Test
  void prepareOnlyKeepsTheWorkDirectoryAndAllowsAnyAgent() {
    RunOptions options = run("run", "codex", "adopt", "greenfield", "--prepare-only");

    assertThat(options.prepareOnly()).isTrue();
    assertThat(options.common().keep()).isTrue();
  }

  @Test
  void claudeCopilotAndCodexAreAgentsAndNoOtherIs() {
    for (String agent : List.of("claude", "copilot", "codex")) {
      assertThat(run("run", agent, "adopt", "greenfield").common().agent()).isEqualTo(agent);
    }
    rejects("Unknown agent 'gemini'", "run", "gemini", "adopt", "greenfield");
  }

  @Test
  void aModelAndTrialsAreForEveryAgent() {
    RunOptions options =
        run("run", "codex", "fix-cves", "vulnerable-service", "--model", "gpt-x", "--trials", "2");

    assertThat(options.common().model()).isEqualTo("gpt-x");
    assertThat(options.common().trials()).isEqualTo(2);
  }

  @Test
  void thePermissionAuditIsForClaudeBecauseOnlyItReadsAllowedTools() {
    assertThat(
            run("run", "claude", "adopt", "greenfield", "--audit-permissions")
                .common()
                .auditPermissions())
        .isTrue();
    rejects(
        "--audit-permissions is for claude: Copilot CLI doesn't read a skill's allowed-tools",
        "run",
        "copilot",
        "adopt",
        "greenfield",
        "--audit-permissions");
    rejects(
        "--audit-permissions is for claude: Codex CLI has no per-skill pre-approval",
        "run",
        "codex",
        "adopt",
        "greenfield",
        "--audit-permissions");
  }

  @Test
  void anotherHarnessMayPlayAnyAgentUnderTheAuditToo() {
    assertThat(
            run("run", "codex", "adopt", "greenfield", "--prepare-only", "--audit-permissions")
                .common()
                .auditPermissions())
        .isTrue();
  }

  @Test
  void theUsageNamesEveryAgent() {
    assertThat(Cli.USAGE)
        .contains("agent      claude | copilot | codex")
        .doesNotContain("no headless");
  }

  @Test
  void aProfileIsOnlyForTheSkillsThatTakeOne() {
    rejects(
        "--profile is for fix-findings",
        "run",
        "claude",
        "adopt",
        "greenfield",
        "--profile",
        "strict");
    rejects(
        "--profile is for fix-findings",
        "run",
        "claude",
        "upgrade",
        "previous-sterling",
        "--profile",
        "standard");
    assertThat(
            run("run", "claude", "null-mark-packages", "unmarked-service", "--profile", "lenient")
                .profile())
        .isEqualTo("lenient");
  }

  @Test
  void aProfileMustBeOneOfThree() {
    rejects(
        "--profile is lenient, standard or strict",
        "run",
        "claude",
        "fix-findings",
        "findings",
        "--profile",
        "max");
  }

  @Test
  void leniencyLeavesNothingToFixInTheNewCodeFixture() {
    rejects(
        "findings-new-code has nothing to fix",
        "run",
        "claude",
        "fix-findings",
        "findings-new-code",
        "--profile",
        "lenient");
    assertThat(
            run("run", "claude", "fix-findings", "findings-new-code", "--profile", "strict")
                .profile())
        .isEqualTo("strict");
  }

  @Test
  void rejectsWhatIsWrong() {
    rejects("Unknown skill 'cook'", "run", "claude", "cook", "greenfield");
    rejects("--style is google or aosp", "run", "claude", "adopt", "greenfield", "--style", "k&r");
    rejects("Unknown option '--fast'", "run", "claude", "adopt", "greenfield", "--fast");
    rejects("--model needs a value", "run", "claude", "adopt", "greenfield", "--model");
    rejects(
        "--trials is a whole number of at least 1",
        "run",
        "claude",
        "adopt",
        "greenfield",
        "--trials",
        "0");
    rejects(
        "--trials is a whole number of at least 1",
        "run",
        "claude",
        "adopt",
        "greenfield",
        "--trials",
        "many");
    rejects("run needs an agent, a skill and a fixture", "run", "claude", "adopt");
    rejects("Unknown command 'build'", "build");
  }

  @Test
  void verifyTakesAWorkDirectory() {
    assertThat(Cli.parse(List.of("verify", "/tmp/work")))
        .isEqualTo(new Command.Verify(Path.of("/tmp/work"), null));
    assertThat(Cli.parse(List.of("verify", "--repo", "/sterling", "/tmp/work")))
        .isEqualTo(new Command.Verify(Path.of("/tmp/work"), Path.of("/sterling")));
    rejects("verify needs a work directory", "verify");
    rejects("Unexpected '/tmp/other'", "verify", "/tmp/work", "/tmp/other");
  }

  @Test
  void compareTakesTwoSummaries() {
    assertThat(Cli.parse(List.of("compare", "a.json", "b.json")))
        .isEqualTo(new Command.Compare(Path.of("a.json"), Path.of("b.json")));
    rejects("compare needs a baseline and a current", "compare", "a.json");
  }

  @Test
  void tier1DefaultsToClaudeAndAllProbesAndAcceptsRepeatedProbes() {
    Tier1Options all = ((Command.Tier1) Cli.parse(List.of("tier1"))).options();
    assertThat(all.common().agent()).isEqualTo("claude");
    assertThat(all.probes()).containsExactly(Tier1Probe.values());

    Tier1Options subset =
        ((Command.Tier1)
                Cli.parse(
                    List.of(
                        "tier1",
                        "codex",
                        "--probe",
                        "plan-and-stop-adopt",
                        "--probe",
                        "check-only-fix-cves",
                        "--probe",
                        "plan-and-stop-adopt",
                        "--trials",
                        "2")))
            .options();
    assertThat(subset.common().agent()).isEqualTo("codex");
    assertThat(subset.probes())
        .containsExactly(Tier1Probe.PLAN_AND_STOP_ADOPT, Tier1Probe.CHECK_ONLY_FIX_CVES);
    assertThat(subset.common().trials()).isEqualTo(2);

    rejects("Unknown probe 'nope'", "tier1", "--probe", "nope");
    rejects(
        "--audit-permissions is for claude: Codex CLI has no per-skill pre-approval",
        "tier1",
        "codex",
        "--audit-permissions");
  }

  @Test
  void routingDefaultsToClaudeAndAllCasesAndDeduplicatesRepeatedCases() {
    RoutingOptions all = ((Command.Routing) Cli.parse(List.of("routing"))).options();
    assertThat(all.common().agent()).isEqualTo("claude");
    assertThat(all.cases()).containsExactly(RoutingCase.values());

    RoutingOptions subset =
        ((Command.Routing)
                Cli.parse(
                    List.of(
                        "routing",
                        "copilot",
                        "--case",
                        "adopt-add-sterling",
                        "--case",
                        "negative-maven-cves",
                        "--case",
                        "adopt-add-sterling",
                        "--trials",
                        "3")))
            .options();
    assertThat(subset.common().agent()).isEqualTo("copilot");
    assertThat(subset.cases())
        .containsExactly(RoutingCase.ADOPT_ADD_STERLING, RoutingCase.NEGATIVE_MAVEN_CVES);
    assertThat(subset.common().trials()).isEqualTo(3);

    rejects("Unknown routing case 'nope'", "routing", "--case", "nope");
    rejects("Unknown option '--audit-permissions'", "routing", "claude", "--audit-permissions");
  }

  @Test
  void noArgumentsAskForHelp() {
    assertThat(Cli.parse(List.of())).isEqualTo(new Command.Help());
    assertThat(Cli.parse(List.of("--help"))).isEqualTo(new Command.Help());
    assertThat(Cli.USAGE)
        .contains("evals run")
        .contains("evals tier1")
        .contains("evals routing")
        .contains("Exit codes");
  }
}
