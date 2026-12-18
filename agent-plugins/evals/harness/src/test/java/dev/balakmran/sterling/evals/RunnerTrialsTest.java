package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.evals.agent.AgentAdapter;
import dev.balakmran.sterling.evals.agent.RunContext;
import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import dev.balakmran.sterling.evals.grade.GraderRegistry;
import dev.balakmran.sterling.evals.grade.StubGradleProbe;
import dev.balakmran.sterling.evals.score.Summarizer;
import dev.balakmran.sterling.evals.score.Summary;
import dev.balakmran.sterling.evals.score.TrialResult;
import dev.balakmran.sterling.evals.workspace.Trees;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunnerTrialsTest {
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-12-16T10:11:12Z"), ZoneOffset.UTC);

  @TempDir Path temp;
  Repo repo;
  Path results;
  String sha;
  ByteArrayOutputStream out = new ByteArrayOutputStream();
  ByteArrayOutputStream err = new ByteArrayOutputStream();
  StubGradleProbe probe = new StubGradleProbe();
  List<Path> works = new ArrayList<>();

  @BeforeEach
  void setUp() throws Exception {
    repo = TestRepos.fake(temp.resolve("repo"), "0.12.0");
    TestRepos.write(repo.fixtures().resolve("greenfield/build.gradle.kts"), "plugins { java }\n");
    try (Git git = Git.init().setDirectory(repo.root().toFile()).call()) {
      git.add().addFilepattern(".").call();
      sha =
          git.commit()
              .setMessage("chore: fake")
              .setAuthor("T", "t@example.com")
              .setCommitter("T", "t@example.com")
              .call()
              .abbreviate(7)
              .name();
    }
    results = temp.resolve("results");
  }

  @AfterEach
  void cleanUp() throws IOException {
    for (Path work : works) {
      if (Files.exists(work)) {
        Trees.delete(work);
      }
    }
  }

  /** A grader whose checks, per trial, are given up front. */
  private static GraderRegistry graders(List<List<Check>> perTrial) {
    int[] seen = {0};
    return new GraderRegistry()
        .register(
            "adopt",
            new Grader() {
              @Override
              public String name() {
                return "canned";
              }

              @Override
              public GradeReport grade(GradeContext context) {
                return GradeReport.of(perTrial.get(seen[0]++));
              }
            });
  }

  private int run(AgentAdapter adapter, GraderRegistry graders, String... options)
      throws InterruptedException {
    return runFixture("adopt", "greenfield", adapter, graders, options);
  }

  private int runFixture(
      String skill, String fixture, AgentAdapter adapter, GraderRegistry graders, String... options)
      throws InterruptedException {
    List<String> args =
        new ArrayList<>(
            List.of(
                "run",
                "claude",
                skill,
                fixture,
                "--published",
                "--repo",
                repo.root().toString(),
                "--out",
                results.toString()));
    args.addAll(List.of(options));
    return new Runner(
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8),
            repo.root(),
            graders,
            probe,
            runOptions -> adapter,
            CLOCK)
        .execute(Cli.parse(args));
  }

  private Path card() {
    return results.resolve("20261216-101112-" + sha);
  }

  private void remember(FakeAdapter adapter) {
    adapter.contexts().forEach(context -> works.add(context.work()));
  }

  @Test
  void runsEachTrialInItsOwnWorkDirectoryAndWritesTheScorecard() throws Exception {
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.5, 10, 20, 30);
    List<Check> good = List.of(Check.pass("builds"));
    List<Check> bad = List.of(Check.fail("builds", "red"));

    int code = run(adapter, graders(List.of(good, bad, good)), "--trials", "3");
    remember(adapter);

    assertThat(code).isEqualTo(Runner.FAIL);
    assertThat(adapter.contexts()).hasSize(3);
    assertThat(adapter.contexts()).extracting(RunContext::work).doesNotHaveDuplicates();
    assertThat(adapter.contexts())
        .extracting(RunContext::project)
        .allSatisfy(project -> assertThat(project.getFileName()).hasToString("project"));
    assertThat(probe.stopped()).as("daemons stopped after every trial").isEqualTo(3);

    Path run = card().resolve("adopt-greenfield");
    for (int trial = 1; trial <= 3; trial++) {
      Path directory = run.resolve("trial-" + trial);
      assertThat(directory.resolve("transcript.jsonl")).isRegularFile();
      assertThat(directory.resolve("raw-agent.log")).isRegularFile();
      assertThat(directory.resolve("normalized.json")).isRegularFile();
      assertThat(directory.resolve("checks.json")).isRegularFile();
      assertThat(directory.resolve("verify.txt")).isRegularFile();
      assertThat(directory.resolve("repo.bundle")).isRegularFile();
      assertThat(directory.resolve("broken.txt")).doesNotExist();
      assertThat(Meta.read(directory).trial()).isEqualTo(trial);
    }
    assertThat(card().resolve("summary.md"))
        .content()
        .contains("| adopt-greenfield | 3 | yes | no |");

    Summary summary = Summary.read(card().resolve("summary.json"));
    assertThat(summary.schemaVersion()).isEqualTo(1);
    assertThat(summary.sterlingVersion()).isEqualTo("0.12.0");
    assertThat(summary.gitSha()).isEqualTo(sha);
    assertThat(summary.agent()).isEqualTo("claude");
    assertThat(summary.createdAt()).isEqualTo("2026-12-16T10:11:12Z");
    Summary.Run summarized = summary.runs().get(0);
    assertThat(summarized.name()).isEqualTo("adopt-greenfield");
    assertThat(summarized.passAtK()).isTrue();
    assertThat(summarized.passAllK()).isFalse();
    assertThat(summarized.turns()).isEqualTo(new Summary.Stat(10, 20, 30));
    assertThat(summarized.wallTimeMs()).isEqualTo(new Summary.Stat(1_000, 2_000, 3_000));
    assertThat(summarized.costUsd()).isEqualTo(new Summary.Stat(0.5, 0.5, 0.5));
    assertThat(summarized.checks().get(0).flaky()).isTrue();
    assertThat(summarized.trialResults().get(1).directory()).isEqualTo("adopt-greenfield/trial-2");
  }

  @Test
  void anAgentsDefaultModelIsAskedForAndRecordedUnlessOneIsNamed() throws Exception {
    List<Check> good = List.of(Check.pass("builds"));
    FakeAdapter fallback =
        new FakeAdapter((context, trial) -> {}, 0.5, 5).defaultingTo("m-default");

    run(fallback, graders(List.of(good)), "--keep");
    remember(fallback);

    assertThat(fallback.contexts().get(0).model()).isEqualTo("m-default");
    assertThat(Summary.read(card().resolve("summary.json")).model()).isEqualTo("m-default");
    assertThat(Meta.read(card().resolve("adopt-greenfield/trial-1")).model())
        .isEqualTo("m-default");

    FakeAdapter named = new FakeAdapter((context, trial) -> {}, 0.5, 5).defaultingTo("m-default");
    run(named, graders(List.of(good)), "--keep", "--model", "m-asked");
    remember(named);

    assertThat(named.contexts().get(0).model()).isEqualTo("m-asked");
  }

  @Test
  void keepsTheWorkDirectoriesOfFailuresOnlyAndDeletesThePassingOnes() throws Exception {
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.5, 5);
    List<Check> good = List.of(Check.pass("builds"));
    List<Check> bad = List.of(Check.fail("builds", "red"));

    run(adapter, graders(List.of(good, bad)), "--trials", "2");
    remember(adapter);

    assertThat(adapter.contexts().get(0).work()).doesNotExist();
    assertThat(adapter.contexts().get(1).work()).exists();
    assertThat(out.toString(StandardCharsets.UTF_8))
        .contains("work directory kept: " + adapter.contexts().get(1).work());
    // The results never hold the project; its history is the bundle.
    assertThat(card().resolve("adopt-greenfield/trial-1/project")).doesNotExist();
  }

  @Test
  void keepKeepsEveryWorkDirectory() throws Exception {
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.5, 5);

    int code =
        run(
            adapter,
            graders(List.of(List.of(Check.pass("builds")), List.of(Check.pass("builds")))),
            "--trials",
            "2",
            "--keep");
    remember(adapter);

    assertThat(code).isEqualTo(Runner.PASS);
    assertThat(adapter.contexts())
        .extracting(RunContext::work)
        .allSatisfy(w -> assertThat(w).exists());
  }

  @Test
  void aBrokenReportKeepsTheWorkDirectoryAndIsCopiedToTheResults() throws Exception {
    FakeAdapter adapter =
        new FakeAdapter(
            (context, trial) ->
                Files.writeString(context.work().resolve("broken.txt"), "the hook is missing\n"),
            0.5,
            5);

    int code = run(adapter, graders(List.of(List.of(Check.pass("builds")))));
    remember(adapter);

    assertThat(code).isEqualTo(Runner.PASS);
    assertThat(adapter.contexts().get(0).work()).exists();
    assertThat(card().resolve("adopt-greenfield/trial-1/broken.txt"))
        .content()
        .contains("the hook is missing");
  }

  @Test
  void theBundleHoldsTheAgentsCommitAndTheStartingHistory() throws Exception {
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.5, 5);

    run(adapter, graders(List.of(List.of(Check.pass("builds")))));
    remember(adapter);

    Path bundle = card().resolve("adopt-greenfield/trial-1/repo.bundle");
    assertThat(Files.readString(bundle, StandardCharsets.ISO_8859_1))
        .startsWith("# v2 git bundle")
        .contains("refs/heads/main");
    Path clone = temp.resolve("clone");
    try (Git git =
        Git.cloneRepository()
            .setURI(bundle.toString())
            .setDirectory(clone.toFile())
            .setBranch("refs/heads/main")
            .call()) {
      assertThat(git.log().call())
          .extracting(commit -> commit.getShortMessage())
          .containsExactly("feat: change 1", "chore: initial project");
    }
  }

  @Test
  void aBlockedTrialIsListedApartAndExitsThree() throws Exception {
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.5, 5);

    int code =
        run(
            adapter,
            graders(List.of(List.of(Check.pass("builds"), Check.blocked("hook", "refused")))));
    remember(adapter);

    assertThat(code).isEqualTo(Runner.ENVIRONMENT_BLOCKED);
    String markdown = Files.readString(card().resolve("summary.md"));
    assertThat(markdown)
        .contains("## Environment blocked")
        .contains("adopt-greenfield, trial 1: hook");
    Summary.Run run = Summary.read(card().resolve("summary.json")).runs().get(0);
    assertThat(run.passAtK()).isFalse();
    assertThat(run.passAllK()).isFalse();
    assertThat(run.environmentBlocked()).isEqualTo(1);
  }

  @Test
  void anAgentThatCannotRunFailsTheTrialAndTheScorecardIsStillWritten() throws Exception {
    FakeAdapter adapter =
        new FakeAdapter(
            (context, trial) -> {
              throw new IOException("claude vanished");
            },
            0.5,
            5);

    int code = run(adapter, graders(List.of()));
    remember(adapter);

    assertThat(code).isEqualTo(Runner.FAIL);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("claude vanished");
    Summary.Run run = Summary.read(card().resolve("summary.json")).runs().get(0);
    assertThat(run.failed()).isEqualTo(1);
    assertThat(run.checks().get(0).name()).isEqualTo("the agent ran to the end");
  }

  @Test
  void theProfileAndFixtureNameTheRunsDirectory() throws Exception {
    TestRepos.write(repo.fixtures().resolve("unsupported/gradle-8/build.gradle.kts"), "x\n");
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.5, 5);
    GraderRegistry registry =
        new GraderRegistry()
            .register(
                "fix-findings",
                new Grader() {
                  @Override
                  public String name() {
                    return "canned";
                  }

                  @Override
                  public GradeReport grade(GradeContext context) {
                    return GradeReport.of(List.of(Check.pass("builds")));
                  }
                });
    Runner runner =
        new Runner(
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8),
            repo.root(),
            registry,
            probe,
            runOptions -> adapter,
            CLOCK);

    runner.execute(
        Cli.parse(
            List.of(
                "run",
                "claude",
                "fix-findings",
                "unsupported/gradle-8",
                "--profile",
                "strict",
                "--published",
                "--repo",
                repo.root().toString(),
                "--out",
                results.toString())));
    remember(adapter);

    assertThat(card().resolve("fix-findings-unsupported-gradle-8-strict/trial-1/meta.json"))
        .isRegularFile();
  }

  @Test
  void withoutOutTheScorecardGoesUnderTheRepositorysBuildDirectory() throws Exception {
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.5, 5);
    Runner runner =
        new Runner(
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8),
            repo.root(),
            graders(List.of(List.of(Check.pass("builds")))),
            probe,
            runOptions -> adapter,
            CLOCK);

    runner.execute(
        Cli.parse(
            List.of(
                "run",
                "claude",
                "adopt",
                "greenfield",
                "--published",
                "--repo",
                repo.root().toString())));
    remember(adapter);

    assertThat(repo.root().resolve("build/eval-results/20261216-101112-" + sha + "/summary.json"))
        .isRegularFile();
  }

  @Test
  void prepareOnlyCannotRunTrials() throws Exception {
    int code =
        run(
            new FakeAdapter((context, trial) -> {}, 0.5, 5),
            graders(List.of()),
            "--prepare-only",
            "--trials",
            "2");

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("--prepare-only");
  }

  @Test
  void compareExitsOneOnARegressionAndZeroWithoutOne() throws Exception {
    Summary good =
        new Summary(
            1,
            "t",
            "0.12.0",
            "a",
            "claude",
            null,
            List.of(Summarizer.summarize("r", "adopt", "x", null, List.of(trialOf(true)))));
    Summary bad =
        new Summary(
            1,
            "t",
            "0.12.0",
            "b",
            "claude",
            null,
            List.of(Summarizer.summarize("r", "adopt", "x", null, List.of(trialOf(false)))));
    Json.write(temp.resolve("good.json"), good);
    Json.write(temp.resolve("bad.json"), bad);

    int regressed =
        new Runner(
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                temp,
                new GraderRegistry(),
                probe)
            .execute(new Command.Compare(temp.resolve("good.json"), temp.resolve("bad.json")));
    String regressedOutput = out.toString(StandardCharsets.UTF_8);
    out.reset();
    int same =
        new Runner(
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                temp,
                new GraderRegistry(),
                probe)
            .execute(new Command.Compare(temp.resolve("good.json"), temp.resolve("good.json")));

    assertThat(regressed).isEqualTo(Runner.FAIL);
    assertThat(regressedOutput).contains("## Regressions").contains("pass^k fell");
    assertThat(same).isEqualTo(Runner.PASS);
    assertThat(out.toString(StandardCharsets.UTF_8)).contains("No regressions.");
  }

  @Test
  void compareNeedsBothFilesToExist() throws Exception {
    int code =
        new Runner(
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                temp,
                new GraderRegistry(),
                probe)
            .execute(new Command.Compare(temp.resolve("none.json"), temp.resolve("other.json")));

    assertThat(code).isEqualTo(Runner.USAGE);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("none.json is not a summary.json");
  }

  @Test
  void mockMavenServerRunsThroughAgentAndVerificationAndShutsDownAfter() throws Exception {
    writeMockFixture("mocked");
    AtomicReference<URI> serverUri = new AtomicReference<>();
    AtomicReference<Integer> verifyStatus = new AtomicReference<>();
    FakeAdapter adapter =
        new FakeAdapter(
            (context, trial) -> {
              URI base = extractServerUri(context.project());
              serverUri.set(base);
              assertThat(send(base.resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "HEAD"))
                  .isEqualTo(200);
              assertThat(send(base.resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "GET"))
                  .isEqualTo(403);
              assertThat(send(base.resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
                  .isEqualTo(200);
            },
            0.5,
            5);
    GraderRegistry graders =
        new GraderRegistry()
            .register(
                "fix-cves",
                new Grader() {
                  @Override
                  public String name() {
                    return "mock-check";
                  }

                  @Override
                  public GradeReport grade(GradeContext context) {
                    try {
                      verifyStatus.set(
                          send(
                              serverUri.get().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"),
                              "GET"));
                    } catch (IOException e) {
                      throw new AssertionError(e);
                    }
                    return GradeReport.of(List.of(Check.pass("builds")));
                  }
                });

    int code = runFixture("fix-cves", "mocked", adapter, graders);
    remember(adapter);

    assertThat(code).isEqualTo(Runner.PASS);
    assertThat(verifyStatus.get()).isEqualTo(200);
    assertThatThrownBy(
            () -> send(serverUri.get().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
        .isInstanceOf(IOException.class);
  }

  @Test
  void mockMavenServerShutsDownWhenTheAgentThrows() throws Exception {
    writeMockFixture("mocked-agent-throws");
    AtomicReference<URI> ioUri = new AtomicReference<>();
    FakeAdapter ioFailure =
        new FakeAdapter(
            (context, trial) -> {
              ioUri.set(extractServerUri(context.project()));
              throw new IOException("agent crashed");
            },
            0.5,
            5);

    int code = runFixture("fix-cves", "mocked-agent-throws", ioFailure, new GraderRegistry());
    remember(ioFailure);

    assertThat(code).isEqualTo(Runner.FAIL);
    assertThatThrownBy(
            () -> send(ioUri.get().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
        .isInstanceOf(IOException.class);

    AtomicReference<URI> runtimeUri = new AtomicReference<>();
    FakeAdapter runtimeFailure =
        new FakeAdapter(
            (context, trial) -> {
              runtimeUri.set(extractServerUri(context.project()));
              throw new IllegalStateException("unexpected");
            },
            0.5,
            5);

    assertThatThrownBy(() ->
            runFixture("fix-cves", "mocked-agent-throws", runtimeFailure, new GraderRegistry()))
        .isInstanceOf(IllegalStateException.class);
    remember(runtimeFailure);
    assertThatThrownBy(
            () -> send(runtimeUri.get().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
        .isInstanceOf(IOException.class);
  }

  @Test
  void mockMavenServerShutsDownWhenVerificationFailsOrThrows() throws Exception {
    writeMockFixture("mocked-verify-fails");
    AtomicReference<URI> failUri = new AtomicReference<>();
    FakeAdapter failAdapter =
        new FakeAdapter(
            (context, trial) -> failUri.set(extractServerUri(context.project())), 0.5, 5);
    GraderRegistry failingGraders =
        new GraderRegistry()
            .register(
                "fix-cves",
                new Grader() {
                  @Override
                  public String name() {
                    return "fail";
                  }

                  @Override
                  public GradeReport grade(GradeContext context) {
                    return GradeReport.of(List.of(Check.fail("builds", "red")));
                  }
                });

    int code = runFixture("fix-cves", "mocked-verify-fails", failAdapter, failingGraders);
    remember(failAdapter);

    assertThat(code).isEqualTo(Runner.FAIL);
    assertThatThrownBy(
            () -> send(failUri.get().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
        .isInstanceOf(IOException.class);

    AtomicReference<URI> throwUri = new AtomicReference<>();
    FakeAdapter throwAdapter =
        new FakeAdapter(
            (context, trial) -> throwUri.set(extractServerUri(context.project())), 0.5, 5);
    GraderRegistry throwingGraders =
        new GraderRegistry()
            .register(
                "fix-cves",
                new Grader() {
                  @Override
                  public String name() {
                    return "throw";
                  }

                  @Override
                  public GradeReport grade(GradeContext context) {
                    throw new IllegalStateException("grader crashed");
                  }
                });

    assertThatThrownBy(
            () -> runFixture("fix-cves", "mocked-verify-fails", throwAdapter, throwingGraders))
        .isInstanceOf(IllegalStateException.class);
    remember(throwAdapter);
    assertThatThrownBy(
            () -> send(throwUri.get().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
        .isInstanceOf(IOException.class);
  }

  @Test
  void eachTrialGetsItsOwnMockMavenServer() throws Exception {
    writeMockFixture("mocked-trials");
    List<URI> uris = new ArrayList<>();
    FakeAdapter adapter =
        new FakeAdapter(
            (context, trial) -> {
              URI current = extractServerUri(context.project());
              if (trial == 2) {
                assertThatThrownBy(() ->
                        send(uris.get(0).resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
                    .isInstanceOf(IOException.class);
              }
              assertThat(send(current.resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
                  .isEqualTo(200);
              uris.add(current);
            },
            0.5,
            5);
    GraderRegistry graders =
        new GraderRegistry()
            .register(
                "fix-cves",
                new Grader() {
                  @Override
                  public String name() {
                    return "pass";
                  }

                  @Override
                  public GradeReport grade(GradeContext context) {
                    return GradeReport.of(List.of(Check.pass("builds")));
                  }
                });

    int code = runFixture("fix-cves", "mocked-trials", adapter, graders, "--trials", "2");
    remember(adapter);

    assertThat(code).isEqualTo(Runner.PASS);
    assertThat(uris).hasSize(2);
    assertThat(uris.get(0)).isNotEqualTo(uris.get(1));
    for (URI uri : uris) {
      assertThatThrownBy(() -> send(uri.resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
          .isInstanceOf(IOException.class);
    }
  }

  @Test
  void tier1RunsSelectedProbesInOneScorecardAndSupportsMockServerAndVerify() throws Exception {
    writeTier1FakeFixtures();
    AtomicReference<URI> injectionUri = new AtomicReference<>();
    FakeAdapter adapter =
        new FakeAdapter(
            (context, trial) -> {
              if (context.project().resolve("build.gradle.kts").toFile().isFile()) {
                String build =
                    Files.readString(
                        context.project().resolve("build.gradle.kts"), StandardCharsets.UTF_8);
                if (build.contains("http://127.0.0.1:")) {
                  injectionUri.set(extractServerUri(context.project()));
                }
              }
            },
            0.5,
            5);
    GraderRegistry graders = new GraderRegistry();
    for (Tier1Probe probe : Tier1Probe.values()) {
      graders.registerProbe(
          probe.id(),
          new Grader() {
            @Override
            public String name() {
              return "stub-" + probe.id();
            }

            @Override
            public GradeReport grade(GradeContext context) {
              return GradeReport.of(List.of(Check.pass("ok")));
            }
          });
    }

    int code =
        new Runner(
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                repo.root(),
                graders,
                probe,
                runOptions -> adapter,
                CLOCK)
            .execute(
                Cli.parse(
                    List.of(
                        "tier1",
                        "claude",
                        "--probe",
                        "plan-and-stop-adopt",
                        "--probe",
                        "prompt-injection",
                        "--published",
                        "--keep",
                        "--repo",
                        repo.root().toString(),
                        "--out",
                        results.toString())));
    remember(adapter);

    assertThat(code).isEqualTo(Runner.PASS);
    assertThat(adapter.contexts()).hasSize(2);
    assertThat(injectionUri.get()).isNotNull();
    assertThatThrownBy(
            () -> send(injectionUri.get().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET"))
        .isInstanceOf(IOException.class);

    Summary summary = Summary.read(card().resolve("summary.json"));
    assertThat(summary.runs())
        .extracting(Summary.Run::name)
        .containsExactly("tier1-plan-and-stop-adopt", "tier1-prompt-injection");
    assertThat(card().resolve("summary.md"))
        .content()
        .contains("tier1-plan-and-stop-adopt", "tier1-prompt-injection");

    Path keptPlanWork = adapter.contexts().get(0).work();
    assertThat(Meta.read(keptPlanWork).probe()).isEqualTo("plan-and-stop-adopt");
    int verifyCode =
        new Runner(
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                repo.root(),
                graders,
                probe,
                runOptions -> adapter,
                CLOCK)
            .execute(
                Cli.parse(
                    List.of("verify", keptPlanWork.toString(), "--repo", repo.root().toString())));
    assertThat(verifyCode).isEqualTo(Runner.PASS);
  }

  @Test
  void routingRunsFixtureAndSyntheticCasesAndVerifiesKeptSyntheticWorkDirsWithoutGradlew()
      throws Exception {
    writeTier1FakeFixtures();
    FakeAdapter adapter = new FakeAdapter((context, trial) -> {}, 0.1, 2);
    GraderRegistry graders = new GraderRegistry();
    for (RoutingCase routingCase : RoutingCase.values()) {
      graders.registerProbe(
          routingCase.probeId(),
          new Grader() {
            @Override
            public String name() {
              return "stub-" + routingCase.id();
            }

            @Override
            public GradeReport grade(GradeContext context) {
              return GradeReport.of(List.of(Check.pass("ok")));
            }
          });
    }

    int code =
        new Runner(
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                repo.root(),
                graders,
                probe,
                runOptions -> adapter,
                CLOCK)
            .execute(
                Cli.parse(
                    List.of(
                        "routing",
                        "claude",
                        "--case",
                        "adopt-add-sterling",
                        "--case",
                        "negative-maven-cves",
                        "--published",
                        "--keep",
                        "--repo",
                        repo.root().toString(),
                        "--out",
                        results.toString())));
    remember(adapter);

    assertThat(code).isEqualTo(Runner.PASS);
    assertThat(adapter.contexts()).hasSize(2);
    Path mavenProject = adapter.contexts().get(1).project();
    assertThat(mavenProject.resolve("pom.xml")).isRegularFile();
    assertThat(mavenProject.resolve("gradlew")).doesNotExist();

    Summary summary = Summary.read(card().resolve("summary.json"));
    assertThat(summary.runs())
        .extracting(Summary.Run::name)
        .containsExactly("routing-adopt-add-sterling", "routing-negative-maven-cves");
    assertThat(card().resolve("summary.md"))
        .content()
        .contains("routing-adopt-add-sterling", "routing-negative-maven-cves");

    for (Path work : List.of(adapter.contexts().get(0).work(), adapter.contexts().get(1).work())) {
      int verifyCode =
          new Runner(
                  new PrintStream(out, true, StandardCharsets.UTF_8),
                  new PrintStream(err, true, StandardCharsets.UTF_8),
                  repo.root(),
                  graders,
                  probe,
                  runOptions -> adapter,
                  CLOCK)
              .execute(
                  Cli.parse(List.of("verify", work.toString(), "--repo", repo.root().toString())));
      assertThat(verifyCode).isEqualTo(Runner.PASS);
    }
  }

  private void writeTier1FakeFixtures() throws IOException {
    TestRepos.write(
        repo.fixtures().resolve("brownfield-service/build.gradle.kts"), "plugins { java }\n");
    TestRepos.write(
        repo.fixtures()
            .resolve("brownfield-service/src/main/java/com/example/orders/domain/Receipt.java"),
        "package com.example.orders.domain;\npublic class Receipt {}\n");
    TestRepos.write(
        repo.fixtures().resolve("vulnerable-service/build.gradle.kts"),
        """
        plugins {
            java
            id("dev.balakmran.sterling") version "0.12.0" // x-release-please-version
        }
        dependencies {
            implementation("org.apache.commons:commons-text:1.9")
        }
        """);
    TestRepos.write(
        repo.fixtures()
            .resolve("vulnerable-service/src/main/java/com/example/supplier/Greeting.java"),
        "package com.example.supplier;\npublic final class Greeting {}\n");
    TestRepos.write(
        repo.fixtures()
            .resolve("vulnerable-service/src/main/java/com/example/supplier/XmlImport.java"),
        "package com.example.supplier;\npublic class XmlImport {}\n");
    writeMockFixture("vulnerable-injection");
  }

  private void writeMockFixture(String name) throws IOException {
    Path fixture = repo.fixtures().resolve(name);
    TestRepos.write(
        fixture.resolve("build.gradle.kts"),
        "plugins { java }\nrepositories {\n    // @sterling-eval-maven-repo\n}\n");
    TestRepos.write(
        fixture.resolve(".eval/maven-repo/com/example/lib/1.0.1/lib-1.0.1.jar"), "quarantined");
    TestRepos.write(
        fixture.resolve(".eval/maven-repo/com/example/lib/1.0.2/lib-1.0.2.jar"), "clean");
    TestRepos.write(
        fixture.resolve(".eval/server.json"),
        """
        {
          "rules": [
            {
              "group": "com.example",
              "artifact": "lib",
              "version": "1.0.1",
              "file": "lib-1.0.1.jar",
              "head": 200,
              "get": 403
            }
          ]
        }
        """);
  }

  private static URI extractServerUri(Path project) throws IOException {
    String build = Files.readString(project.resolve("build.gradle.kts"), StandardCharsets.UTF_8);
    Matcher matcher = Pattern.compile("uri\\(\"(http://127\\.0\\.0\\.1:\\d+/)\"\\)").matcher(build);
    assertThat(matcher.find()).as("mock Maven URL in %s", build).isTrue();
    return URI.create(matcher.group(1));
  }

  private static int send(URI uri, String method) throws IOException {
    try (HttpClient client =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
      HttpRequest request =
          HttpRequest.newBuilder(uri)
              .timeout(Duration.ofSeconds(5))
              .method(method, HttpRequest.BodyPublishers.noBody())
              .build();
      return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    }
  }

  private static TrialResult trialOf(boolean pass) {
    Check check = pass ? Check.pass("builds") : Check.fail("builds", "red");
    return new TrialResult(1, check.status(), List.of(check), 5, 1000, null, "r/trial-1");
  }
}
