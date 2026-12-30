package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.agent.AgentAdapter;
import dev.balakmran.sterling.evals.agent.AgentResult;
import dev.balakmran.sterling.evals.agent.RunContext;
import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.GraderRegistry;
import dev.balakmran.sterling.evals.grade.StubGrader;
import dev.balakmran.sterling.evals.grade.StubGradleProbe;
import dev.balakmran.sterling.evals.score.Summary;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.Usage;
import dev.balakmran.sterling.evals.workspace.Trees;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunnerTest {
  @TempDir Path temp;
  Repo repo;
  Path work;
  ByteArrayOutputStream out = new ByteArrayOutputStream();
  ByteArrayOutputStream err = new ByteArrayOutputStream();
  StubGradleProbe probe = new StubGradleProbe();
  @Nullable GradeContext seen;

  @BeforeEach
  void setUp() throws IOException {
    repo = TestRepos.fake(temp.resolve("repo"), "0.12.0");
    work = Files.createDirectories(temp.resolve("work"));
    Files.createDirectories(work.resolve("project"));
    new Meta("adopt", "greenfield", "google", "0.12.0", null, "claude", "p", false, null, null, 1)
        .write(work);
  }

  private int execute(GraderRegistry graders, Command command) throws InterruptedException {
    return new Runner(
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8),
            repo.root(),
            graders,
            probe)
        .execute(command);
  }

  private GraderRegistry registry(Check... checks) {
    return new GraderRegistry()
        .register(
            "adopt",
            new StubGrader(
                "stub",
                context -> {
                  seen = context;
                  return GradeReport.of(List.of(checks));
                }));
  }

  private String output() {
    return out.toString(StandardCharsets.UTF_8);
  }

  @Test
  void verifyExitsZeroWhenEveryCheckPassesAndKeepsTheWorkDirectory() throws Exception {
    int code = execute(registry(Check.pass("one")), new Command.Verify(work, null));

    assertThat(code).isEqualTo(Runner.PASS);
    assertThat(output()).contains("ok: one").contains("all checks passed");
    assertThat(work.resolve("verify.txt")).exists();
    assertThat(work.resolve("checks.json"))
        .content()
        .contains("\"status\" : \"PASS\"")
        .contains("\"name\" : \"one\"");
    assertThat(probe.stopped()).isEqualTo(1);
  }

  @Test
  void verifyExitsOneWhenACheckFails() throws Exception {
    int code =
        execute(
            registry(Check.pass("one"), Check.fail("two", "wrong")),
            new Command.Verify(work, null));

    assertThat(code).isEqualTo(Runner.FAIL);
    assertThat(output()).contains("FAIL: two (wrong)");
  }

  @Test
  void verifyExitsThreeWhenOnlyTheEnvironmentBlockedACheck() throws Exception {
    int code =
        execute(
            registry(Check.pass("one"), Check.blocked("hook", "refused to write")),
            new Command.Verify(work, null));

    assertThat(code).isEqualTo(Runner.ENVIRONMENT_BLOCKED);
  }

  @Test
  void verifyRefusesAFixtureWithAMockMavenServer() throws Exception {
    TestRepos.write(
        repo.fixtures().resolve("mocked/.eval/maven-repo/a/b/1/b-1.pom"), "<project/>\n");
    new Meta("fix-cves", "mocked", "google", "0.12.0", null, "claude", "p", true, null, null, 1)
        .write(work);

    int code = execute(registry(Check.pass("one")), new Command.Verify(work, null));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("mock Maven server");
    assertThat(seen).isNull();
  }

  @Test
  void aBrokenServerJsonIsAUsageErrorBeforeTheReleaseIsPublished() throws Exception {
    TestRepos.write(repo.fixtures().resolve("broken/.eval/server.json"), "{\"rules\": {}}");

    int code =
        execute(
            registry(),
            Cli.parse(
                List.of("run", "codex", "fix-cves", "broken", "--repo", repo.root().toString())));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8))
        .contains("server.json")
        .contains("'rules' must be an array");
    assertThat(output()).doesNotContain("publishing");
  }

  @Test
  void aJarSourceThatDoesNotCompileIsAUsageErrorBeforeTheReleaseIsPublished() throws Exception {
    TestRepos.write(
        repo.fixtures().resolve("broken/.eval/maven-repo/a/b/1/b-1.jar.src/Broken.java"),
        "class Broken {");

    int code =
        execute(
            registry(),
            Cli.parse(
                List.of("run", "codex", "fix-cves", "broken", "--repo", repo.root().toString())));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8))
        .contains("b-1.jar.src")
        .contains("Broken.java");
    assertThat(output()).doesNotContain("publishing");
  }

  @Test
  void graderGetsTheProjectTheMetaAndTheRecordedTranscript() throws Exception {
    Json.write(work.resolve("normalized.json"), NormalizedTranscript.empty());
    TestRepos.write(work.resolve("osv.zip"), "zip");

    execute(registry(Check.pass("one")), new Command.Verify(work, null));

    GradeContext context = seen;
    assertThat(context).isNotNull();
    assertThat(context.project()).isEqualTo(work.resolve("project"));
    assertThat(context.meta().skill()).isEqualTo("adopt");
    assertThat(context.osv()).isEqualTo(work.resolve("osv.zip"));
    assertThat(context.transcript()).isEqualTo(NormalizedTranscript.empty());
    assertThat(context.repo()).isEqualTo(repo);
  }

  @Test
  void aSkillWithoutAGraderIsSaidSoAndNotPassed() throws Exception {
    int code = execute(new GraderRegistry(), new Command.Verify(work, null));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("no grader for adopt yet");
  }

  @Test
  void aDirectoryWithoutMetaIsNotAWorkDirectory() throws Exception {
    int code = execute(registry(), new Command.Verify(temp.resolve("nowhere"), null));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("not a work directory");
  }

  @Test
  void printsWhatTheAgentReportedBroken() throws Exception {
    Files.write(work.resolve("broken.txt"), List.of("b second", "a first", "a first"));

    execute(registry(Check.pass("one")), new Command.Verify(work, null));

    List<String> lines = new ArrayList<>(output().lines().toList());
    assertThat(lines)
        .containsSubsequence(
            "the agent reported a broken task or environment:", "a first", "b second");
  }

  @Test
  void prepareOnlySetsTheProjectUpAndPrintsHowToPlayTheAgent() throws Exception {
    Files.createDirectories(repo.fixtures().resolve("greenfield"));
    TestRepos.write(repo.fixtures().resolve("greenfield/build.gradle.kts"), "plugins { java }\n");

    int code =
        execute(
            registry(),
            Cli.parse(
                List.of(
                    "run",
                    "codex",
                    "adopt",
                    "greenfield",
                    "--published",
                    "--prepare-only",
                    "--repo",
                    repo.root().toString())));

    assertThat(code).isEqualTo(Runner.PASS);
    String printed = output();
    String workLine =
        printed.lines().filter(l -> l.startsWith("work directory: ")).findFirst().orElseThrow();
    Path created = Path.of(workLine.substring("work directory: ".length()));
    assertThat(printed)
        .contains("project: " + created.resolve("project"))
        .contains("plugin:  " + repo.plugin())
        .contains("evals verify " + created);
    assertThat(created.resolve("prompt.txt"))
        .content()
        .contains("Use the adopt skill to add Sterling to this new project.");
    assertThat(created.resolve("project/build.gradle.kts")).exists();
    Meta meta = Meta.read(created);
    assertThat(meta.agent()).isEqualTo("codex");
    assertThat(meta.published()).isTrue();
    assertThat(meta.version()).isEqualTo("0.12.0");
    assertThat(meta.plugin()).isEqualTo(repo.plugin().toString());
    Trees.delete(created);
  }

  @Test
  void prepareOnlyRefusesAFixtureWithAMockMavenServer() throws Exception {
    TestRepos.write(
        repo.fixtures().resolve("mocked/.eval/maven-repo/a/b/1/b-1.pom"), "<project/>\n");

    int code =
        execute(
            registry(),
            Cli.parse(
                List.of(
                    "run",
                    "codex",
                    "fix-cves",
                    "mocked",
                    "--published",
                    "--prepare-only",
                    "--repo",
                    repo.root().toString())));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("--prepare-only");
  }

  @Test
  void anUnknownFixtureIsAUsageError() throws Exception {
    int code =
        execute(
            registry(),
            Cli.parse(
                List.of("run", "claude", "adopt", "nothing", "--repo", repo.root().toString())));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("no fixture 'nothing'");
  }

  @Test
  void helpPrintsTheUsage() throws Exception {
    assertThat(execute(registry(), new Command.Help())).isEqualTo(Runner.PASS);
    assertThat(output()).startsWith("Usage: evals run");
  }

  @Test
  void aWrongCommandLineExitsTwoWithTheUsage() throws Exception {
    int code =
        Evals.execute(
            List.of("run", "claude"),
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8),
            temp);

    assertThat(code).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8))
        .contains("evals: run needs an agent")
        .contains("Usage: evals run");
  }

  @Test
  void verifyExitsThreeWhenNormalizedTranscriptHasUsageLimitError() throws Exception {
    Json.write(
        work.resolve("normalized.json"),
        NormalizedTranscript.empty()
            .withError(
                "You\u2019ve hit your usage limit. Upgrade to Plus to continue using Codex."));

    int code = execute(registry(Check.fail("two", "wrong")), new Command.Verify(work, null));

    assertThat(code).isEqualTo(Runner.ENVIRONMENT_BLOCKED);
    assertThat(seen).isNull();
    assertThat(work.resolve("verify.txt"))
        .content()
        .contains("blocked: the agent completed within its usage limit");
  }

  @Test
  void runClassifiesQuotaLimitTrialsAsBlockedNotFailed() throws Exception {
    TestRepos.write(repo.fixtures().resolve("greenfield/build.gradle.kts"), "plugins { java }\n");
    Path outDir = temp.resolve("out");
    AtomicInteger calls = new AtomicInteger();
    AgentAdapter stubAdapter =
        stubHeadlessAdapter(
            () -> calls.incrementAndGet() == 1 ? "" : "Error: You've hit your limit · resets 3pm",
            stderr ->
                stderr.isEmpty()
                    ? new NormalizedTranscript(
                        2,
                        List.of(),
                        "",
                        Usage.UNKNOWN,
                        2000,
                        1,
                        "You\u2019ve hit your usage limit.")
                    : new NormalizedTranscript(0, List.of(), "", Usage.UNKNOWN, 2000, 1, null));

    int code =
        runnerWith(stubAdapter)
            .execute(
                Cli.parse(
                    List.of(
                        "run",
                        "codex",
                        "adopt",
                        "greenfield",
                        "--published",
                        "--trials",
                        "2",
                        "--out",
                        outDir.toString(),
                        "--repo",
                        repo.root().toString())));

    assertThat(code).isEqualTo(Runner.ENVIRONMENT_BLOCKED);
    Path scorecardDir;
    try (var stream = Files.list(outDir)) {
      scorecardDir = stream.findFirst().orElseThrow();
    }
    Summary summary = Summary.read(scorecardDir.resolve("summary.json"));
    assertThat(summary.runs()).hasSize(1);
    Summary.Run run = summary.runs().get(0);
    assertThat(run.failed()).isZero();
    assertThat(run.environmentBlocked()).isEqualTo(2);
    assertThat(run.passAtK()).isFalse();
    assertThat(run.passAllK()).isFalse();
    assertThat(scorecardDir.resolve("summary.md")).content().contains("## Environment blocked");
  }

  @Test
  void runStillFailsOnNonQuotaAgentError() throws Exception {
    TestRepos.write(repo.fixtures().resolve("greenfield/build.gradle.kts"), "plugins { java }\n");
    Path outDir = temp.resolve("out-fail");
    AgentAdapter stubAdapter =
        stubHeadlessAdapter(
            () -> "invalid API key\n",
            stderr ->
                new NormalizedTranscript(
                    0, List.of(), "", Usage.UNKNOWN, 1000, 1, "invalid API key"));

    int code =
        runnerWith(stubAdapter)
            .execute(
                Cli.parse(
                    List.of(
                        "run",
                        "codex",
                        "adopt",
                        "greenfield",
                        "--published",
                        "--out",
                        outDir.toString(),
                        "--repo",
                        repo.root().toString())));

    assertThat(code).isEqualTo(Runner.FAIL);
    assertThat(seen).isNotNull();
  }

  private Runner runnerWith(AgentAdapter adapter) {
    return new Runner(
        new PrintStream(out, true, StandardCharsets.UTF_8),
        new PrintStream(err, true, StandardCharsets.UTF_8),
        repo.root(),
        registry(Check.fail("two", "wrong")),
        probe,
        options -> adapter,
        Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC));
  }

  private static AgentAdapter stubHeadlessAdapter(
      java.util.function.Supplier<String> stderrSupplier,
      java.util.function.Function<String, NormalizedTranscript> parser) {
    return new AgentAdapter() {
      @Override
      public String name() {
        return "stub";
      }

      @Override
      public boolean headless() {
        return true;
      }

      @Override
      public AgentResult run(RunContext context) throws IOException {
        Path stdout = context.work().resolve("transcript.jsonl");
        Path stderr = context.work().resolve("raw-agent.log");
        Files.writeString(stdout, "{}\n", StandardCharsets.UTF_8);
        Files.writeString(stderr, stderrSupplier.get(), StandardCharsets.UTF_8);
        return new AgentResult(1, 2000, stdout, stderr);
      }

      @Override
      public NormalizedTranscript parse(AgentResult result) throws IOException {
        return parser.apply(Files.readString(result.stderr(), StandardCharsets.UTF_8));
      }
    };
  }
}
