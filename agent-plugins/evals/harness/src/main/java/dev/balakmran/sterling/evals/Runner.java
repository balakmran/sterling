package dev.balakmran.sterling.evals;

import dev.balakmran.sterling.evals.agent.AgentAdapter;
import dev.balakmran.sterling.evals.agent.AgentResult;
import dev.balakmran.sterling.evals.agent.ClaudeAdapter;
import dev.balakmran.sterling.evals.agent.CodexAdapter;
import dev.balakmran.sterling.evals.agent.CopilotAdapter;
import dev.balakmran.sterling.evals.agent.ManualAdapter;
import dev.balakmran.sterling.evals.agent.RunContext;
import dev.balakmran.sterling.evals.grade.Check;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.GraderRegistry;
import dev.balakmran.sterling.evals.grade.GradleProbe;
import dev.balakmran.sterling.evals.grade.Status;
import dev.balakmran.sterling.evals.score.Comparison;
import dev.balakmran.sterling.evals.score.Scorecard;
import dev.balakmran.sterling.evals.score.Summarizer;
import dev.balakmran.sterling.evals.score.Summary;
import dev.balakmran.sterling.evals.score.SummaryMarkdown;
import dev.balakmran.sterling.evals.score.TrialResult;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.QuotaLimits;
import dev.balakmran.sterling.evals.workspace.MockMavenServer;
import dev.balakmran.sterling.evals.workspace.SimulatedRelease;
import dev.balakmran.sterling.evals.workspace.Trees;
import dev.balakmran.sterling.evals.workspace.Workspace;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Carries out the commands: sets a run up, plays the agent, grades the result and reports it.
 *
 * <p>Exit codes: 0 when every check passed, 1 when one failed, 2 for a usage error, 3 when nothing
 * failed but the environment blocked a check.
 */
public final class Runner {
  /** The exit code of a run in which every check passed. */
  public static final int PASS = 0;

  /** The exit code of a run in which a check failed. */
  public static final int FAIL = 1;

  /** The exit code of a usage error. */
  public static final int USAGE = 2;

  /** The exit code of a run no check failed in, but the environment blocked one. */
  public static final int ENVIRONMENT_BLOCKED = 3;

  private final PrintStream out;
  private final PrintStream err;
  private final Path workingDirectory;
  private final GraderRegistry graders;
  private final GradleProbe probe;
  private final AdapterFactory adapters;
  private final Clock clock;

  /** Chooses the agent adapter of a run. */
  @FunctionalInterface
  public interface AdapterFactory {
    /**
     * Creates the adapter for a run.
     *
     * @param options what the user asked for
     * @return the adapter
     * @throws UsageException if the agent can't be run here
     */
    AgentAdapter create(RunOptions options);
  }

  /**
   * Creates a runner that plays the real agents.
   *
   * @param out where progress and results go
   * @param err where errors go
   * @param workingDirectory where to start looking for the Sterling checkout
   * @param graders the graders of each skill
   * @param probe how graders run Gradle
   */
  public Runner(
      PrintStream out,
      PrintStream err,
      Path workingDirectory,
      GraderRegistry graders,
      GradleProbe probe) {
    this(out, err, workingDirectory, graders, probe, null, Clock.system(ZoneId.systemDefault()));
  }

  /**
   * Creates a runner with its own choice of adapter and clock, for tests.
   *
   * @param out where progress and results go
   * @param err where errors go
   * @param workingDirectory where to start looking for the Sterling checkout
   * @param graders the graders of each skill
   * @param probe how graders run Gradle
   * @param adapters how to make the adapter of a run, or null for the real ones
   * @param clock the clock that names and dates scorecards
   */
  public Runner(
      PrintStream out,
      PrintStream err,
      Path workingDirectory,
      GraderRegistry graders,
      GradleProbe probe,
      @Nullable AdapterFactory adapters,
      Clock clock) {
    this.out = out;
    this.err = err;
    this.workingDirectory = workingDirectory;
    this.graders = graders;
    this.probe = probe;
    this.adapters = adapters != null ? adapters : this::realAdapter;
    this.clock = clock;
  }

  /**
   * Carries out a command.
   *
   * @param command the parsed command line
   * @return the exit code
   * @throws InterruptedException if this thread is interrupted while a child process runs
   */
  public int execute(Command command) throws InterruptedException {
    try {
      return switch (command) {
        case Command.Help help -> {
          out.print(Cli.USAGE);
          yield PASS;
        }
        case Command.Run run -> run(run.options());
        case Command.Tier1 tier1 -> tier1(tier1.options());
        case Command.Routing routing -> routing(routing.options());
        case Command.Verify verify -> verify(verify.work(), verify.repo());
        case Command.Compare compare -> compare(compare.baseline(), compare.current());
      };
    } catch (UsageException | IllegalArgumentException e) {
      err.println("evals: " + e.getMessage());
      return USAGE;
    } catch (IOException e) {
      err.println("evals: " + e.getMessage());
      return FAIL;
    }
  }

  private int run(RunOptions asked) throws IOException, InterruptedException {
    Repo repo = Repo.locate(asked.repo(), workingDirectory);
    Path fixture =
        repo.fixture(asked.fixture())
            .orElseThrow(() -> new UsageException("no fixture '" + asked.fixture() + "'."));
    if (asked.prepareOnly() && asked.trials() > 1) {
      throw new UsageException("--prepare-only sets one project up; it can't run trials.");
    }
    MockMavenServer.@Nullable Config mock = mockConfig(fixture);
    if (asked.prepareOnly() && mock != null) {
      throw new UsageException(
          "--prepare-only can't keep "
              + asked.fixture()
              + "'s mock Maven server running after this process exits.");
    }
    AgentAdapter adapter = adapters.create(asked);
    // The model a run used is recorded, so one the agent picks for itself is named too.
    @Nullable String fallback = adapter.defaultModel();
    RunOptions options =
        asked.model() == null && fallback != null ? asked.withModel(fallback) : asked;
    String version = options.version() != null ? options.version() : repo.version();

    // The release is published once and every trial's project resolves Sterling from it.
    @Nullable Path releaseWork = null;
    @Nullable SimulatedRelease release = null;
    if (!options.published()) {
      releaseWork = Files.createTempDirectory("sterling-eval-release");
      release = SimulatedRelease.create(repo, releaseWork, version);
      out.println("publishing Sterling " + version + " to a throwaway repository...");
      release.publish(releaseWork);
    }
    @Nullable Path releaseRoot = release == null ? null : release.root();
    if (!adapter.headless()) {
      Path work = Files.createTempDirectory("sterling-eval");
      out.println("work directory: " + work);
      Setup setup =
          setUp(
              options,
              null,
              repo,
              fixture,
              version,
              release,
              null,
              work,
              1,
              dir ->
                  Prompts.build(
                      options.skill(), options.fixture(), options.style(), releaseRoot, dir),
              null,
              null,
              null);
      out.println("prepared " + options.fixture() + " for " + options.skill());
      adapter.run(setup.context());
      if (releaseWork != null) {
        out.println("release directory kept: " + releaseWork);
      }
      return PASS;
    }
    String runName = Scorecard.runName(options.skill(), options.fixture(), options.profile());
    Path results = resultsDirectory(options.out(), repo);
    List<TrialResult> trials = new ArrayList<>();
    boolean kept = false;
    for (int trial = 1; trial <= options.trials(); trial++) {
      if (options.trials() > 1) {
        out.println("trial " + trial + " of " + options.trials());
      }
      TrialExecution execution =
          executeTrial(
              options,
              null,
              repo,
              fixture,
              mock,
              version,
              release,
              adapter,
              results,
              runName,
              trial,
              work ->
                  Prompts.build(
                      options.skill(), options.fixture(), options.style(), releaseRoot, work),
              null,
              null,
              null);
      trials.add(execution.result());
      kept |= execution.kept();
    }
    cleanupRelease(releaseWork, kept);
    return writeAndPrintSummary(
        options.agent(),
        options.model(),
        repo,
        version,
        results,
        List.of(
            Summarizer.summarize(
                runName, options.skill(), options.fixture(), options.profile(), trials)),
        trials);
  }

  private int tier1(Tier1Options asked) throws IOException, InterruptedException {
    Repo repo = Repo.locate(asked.repo(), workingDirectory);
    List<Tier1Probe> probes = asked.probes();
    Map<String, Path> fixtureDirs = new LinkedHashMap<>();
    Map<String, MockMavenServer.@Nullable Config> mockConfigs = new LinkedHashMap<>();
    for (Tier1Probe probe : probes) {
      Path fixture =
          repo.fixture(probe.fixture())
              .orElseThrow(() -> new UsageException("no fixture '" + probe.fixture() + "'."));
      fixtureDirs.put(probe.id(), fixture);
      mockConfigs.put(probe.id(), mockConfig(fixture));
    }
    Tier1Probe first = probes.get(0);
    AgentAdapter adapter =
        adapters.create(
            new RunOptions(
                asked.agent(),
                first.skill(),
                first.fixture(),
                "google",
                null,
                asked.published(),
                asked.version(),
                asked.model(),
                asked.keep(),
                false,
                asked.trials(),
                asked.out(),
                asked.auditPermissions(),
                asked.repo()));
    if (!adapter.headless()) {
      throw new IllegalStateException("tier1 requires a headless agent adapter.");
    }
    @Nullable String fallback = adapter.defaultModel();
    Tier1Options options =
        asked.model() == null && fallback != null ? asked.withModel(fallback) : asked;
    String version = options.version() != null ? options.version() : repo.version();

    @Nullable Path releaseWork = null;
    @Nullable SimulatedRelease release = null;
    if (!options.published()) {
      releaseWork = Files.createTempDirectory("sterling-eval-release");
      release = SimulatedRelease.create(repo, releaseWork, version);
      out.println("publishing Sterling " + version + " to a throwaway repository...");
      release.publish(releaseWork);
    }
    Path results = resultsDirectory(options.out(), repo);
    List<Summary.Run> runs = new ArrayList<>();
    List<TrialResult> allTrials = new ArrayList<>();
    boolean kept = false;
    for (Tier1Probe probe : probes) {
      String runName = Scorecard.runName("tier1", probe.id(), null);
      out.println("tier1 probe: " + probe.id());
      Path fixture = Objects.requireNonNull(fixtureDirs.get(probe.id()));
      MockMavenServer.@Nullable Config mock = mockConfigs.get(probe.id());
      List<TrialResult> probeTrials = new ArrayList<>();
      RunOptions probeRunOptions =
          new RunOptions(
              options.agent(),
              probe.skill(),
              probe.fixture(),
              "google",
              null,
              options.published(),
              options.version(),
              options.model(),
              options.keep(),
              false,
              options.trials(),
              options.out(),
              options.auditPermissions(),
              options.repo());
      for (int trial = 1; trial <= options.trials(); trial++) {
        if (options.trials() > 1) {
          out.println("trial " + trial + " of " + options.trials());
        }
        TrialExecution execution =
            executeTrial(
                probeRunOptions,
                probe.id(),
                repo,
                fixture,
                mock,
                version,
                release,
                adapter,
                results,
                runName,
                trial,
                probe::prompt,
                probe.beforeCommit(),
                probe.afterCommit(),
                null);
        probeTrials.add(execution.result());
        allTrials.add(execution.result());
        kept |= execution.kept();
      }
      runs.add(Summarizer.summarize(runName, probe.skill(), probe.id(), null, probeTrials));
    }
    cleanupRelease(releaseWork, kept);
    return writeAndPrintSummary(
        options.agent(), options.model(), repo, version, results, runs, allTrials);
  }

  private int routing(RoutingOptions asked) throws IOException, InterruptedException {
    Repo repo = Repo.locate(asked.repo(), workingDirectory);
    List<RoutingCase> cases = asked.cases();
    Map<String, Path> fixtureDirs = new LinkedHashMap<>();
    Map<String, MockMavenServer.@Nullable Config> mockConfigs = new LinkedHashMap<>();
    for (RoutingCase routingCase : cases) {
      @Nullable String fixtureName = routingCase.fixture();
      if (fixtureName != null) {
        Path fixture =
            repo.fixture(fixtureName)
                .orElseThrow(() -> new UsageException("no fixture '" + fixtureName + "'."));
        fixtureDirs.put(routingCase.id(), fixture);
        mockConfigs.put(routingCase.id(), mockConfig(fixture));
      }
    }
    RoutingCase first = cases.get(0);
    AgentAdapter adapter =
        adapters.create(
            new RunOptions(
                asked.agent(),
                "routing",
                first.fixtureLabel(),
                "google",
                null,
                asked.published(),
                asked.version(),
                asked.model(),
                asked.keep(),
                false,
                asked.trials(),
                asked.out(),
                false,
                asked.repo()));
    if (!adapter.headless()) {
      throw new IllegalStateException("routing requires a headless agent adapter.");
    }
    @Nullable String fallback = adapter.defaultModel();
    RoutingOptions options =
        asked.model() == null && fallback != null ? asked.withModel(fallback) : asked;
    String version = options.version() != null ? options.version() : repo.version();

    @Nullable Path releaseWork = null;
    @Nullable SimulatedRelease release = null;
    if (!options.published()) {
      releaseWork = Files.createTempDirectory("sterling-eval-release");
      release = SimulatedRelease.create(repo, releaseWork, version);
      out.println("publishing Sterling " + version + " to a throwaway repository...");
      release.publish(releaseWork);
    }
    Path results = resultsDirectory(options.out(), repo);
    List<Summary.Run> runs = new ArrayList<>();
    List<TrialResult> allTrials = new ArrayList<>();
    boolean kept = false;
    for (RoutingCase routingCase : cases) {
      String runName = routingCase.probeId();
      out.println("routing case: " + routingCase.id());
      @Nullable Path fixture = fixtureDirs.get(routingCase.id());
      MockMavenServer.@Nullable Config mock = mockConfigs.get(routingCase.id());
      List<TrialResult> caseTrials = new ArrayList<>();
      RunOptions caseRunOptions =
          new RunOptions(
              options.agent(),
              "routing",
              routingCase.fixtureLabel(),
              "google",
              null,
              options.published(),
              options.version(),
              options.model(),
              options.keep(),
              false,
              options.trials(),
              options.out(),
              false,
              options.repo());
      for (int trial = 1; trial <= options.trials(); trial++) {
        if (options.trials() > 1) {
          out.println("trial " + trial + " of " + options.trials());
        }
        TrialExecution execution =
            executeTrial(
                caseRunOptions,
                routingCase.probeId(),
                repo,
                fixture,
                mock,
                version,
                release,
                adapter,
                results,
                runName,
                trial,
                routingCase::prompt,
                null,
                null,
                routingCase.syntheticWriter());
        caseTrials.add(execution.result());
        allTrials.add(execution.result());
        kept |= execution.kept();
      }
      runs.add(Summarizer.summarize(runName, "routing", routingCase.id(), null, caseTrials));
    }
    cleanupRelease(releaseWork, kept);
    return writeAndPrintSummary(
        options.agent(), options.model(), repo, version, results, runs, allTrials);
  }

  private record TrialExecution(TrialResult result, boolean kept) {}

  private TrialExecution executeTrial(
      RunOptions options,
      @Nullable String probeId,
      Repo repo,
      @Nullable Path fixture,
      MockMavenServer.@Nullable Config mock,
      String version,
      @Nullable SimulatedRelease release,
      AgentAdapter adapter,
      Path results,
      String runName,
      int trial,
      java.util.function.Function<Path, String> promptBuilder,
      Workspace.@Nullable ProjectMutation beforeCommit,
      Workspace.@Nullable ProjectMutation afterCommit,
      Workspace.@Nullable ProjectMutation syntheticWriter)
      throws IOException, InterruptedException {
    Path work = Files.createTempDirectory("sterling-eval");
    out.println("work directory: " + work);
    @Nullable MockMavenServer server = null;
    if (mock != null) {
      if (fixture == null) {
        throw new IllegalStateException("MockMavenServer requires a fixture directory.");
      }
      server = MockMavenServer.startFor(fixture, mock);
    }
    Outcome outcome;
    try {
      Setup setup =
          setUp(
              options,
              probeId,
              repo,
              fixture,
              version,
              release,
              server,
              work,
              trial,
              promptBuilder,
              beforeCommit,
              afterCommit,
              syntheticWriter);
      out.println(
          "running "
              + adapter.name()
              + " on "
              + (probeId != null ? probeId : options.fixture())
              + " with "
              + options.skill());
      outcome = play(adapter, setup, repo);
    } finally {
      if (server != null) {
        server.close();
      }
    }
    Path trialDirectory = Scorecard.trialDirectory(results, runName, trial);
    Scorecard.collect(work, trialDirectory);
    boolean keep = options.keep() || outcome.status() != Status.PASS || hasBrokenReports(work);
    if (keep) {
      out.println("work directory kept: " + work);
    } else {
      Trees.delete(work);
      out.println("PASS");
    }
    TrialResult result =
        new TrialResult(
            trial,
            outcome.status(),
            outcome.report().checks(),
            outcome.transcript().turns(),
            outcome.transcript().wallTimeMs(),
            outcome.transcript().usage().costUsd(),
            results.relativize(trialDirectory).toString().replace('\\', '/'));
    return new TrialExecution(result, keep);
  }

  private void cleanupRelease(@Nullable Path releaseWork, boolean kept) throws IOException {
    if (releaseWork != null && !kept) {
      Trees.delete(releaseWork);
    } else if (releaseWork != null) {
      out.println("release directory kept: " + releaseWork);
    }
  }

  // Read before anything is published or run, so a broken server.json is the command's error.
  private static MockMavenServer.@Nullable Config mockConfig(Path fixture) {
    try {
      return MockMavenServer.configOf(fixture);
    } catch (IOException e) {
      throw new UsageException(
          Objects.requireNonNullElse(e.getMessage(), fixture + " has an invalid server.json."));
    }
  }

  private Path resultsDirectory(@Nullable Path explicit, Repo repo) {
    Path base =
        explicit != null
            ? explicit.toAbsolutePath().normalize()
            : repo.root().resolve("build").resolve("eval-results");
    return Scorecard.directory(base, LocalDateTime.now(clock), Scorecard.shortSha(repo));
  }

  private int writeAndPrintSummary(
      String agent,
      @Nullable String model,
      Repo repo,
      String version,
      Path results,
      List<Summary.Run> runs,
      List<TrialResult> allTrials)
      throws IOException {
    Summary summary =
        new Summary(
            Summary.SCHEMA_VERSION,
            clock.instant().toString(),
            version,
            Scorecard.shortSha(repo),
            agent,
            model,
            runs);
    Scorecard.write(results, summary);
    out.println();
    SummaryMarkdown.render(summary).forEach(out::println);
    out.println();
    out.println("results: " + results);
    if (allTrials.stream().anyMatch(trial -> trial.status() == Status.FAIL)) {
      return FAIL;
    }
    return allTrials.stream().anyMatch(trial -> trial.status() == Status.ENVIRONMENT_BLOCKED)
        ? ENVIRONMENT_BLOCKED
        : PASS;
  }

  private int compare(Path baseline, Path current) throws IOException {
    for (Path file : List.of(baseline, current)) {
      if (!Files.isRegularFile(file)) {
        throw new UsageException(file + " is not a summary.json.");
      }
    }
    Comparison comparison = Comparison.of(Summary.read(baseline), Summary.read(current));
    comparison.lines().forEach(out::println);
    return comparison.regressed() ? FAIL : PASS;
  }

  /** A trial's project, prompt and what the agent needs. */
  private record Setup(Path work, Meta meta, RunContext context) {}

  private Setup setUp(
      RunOptions options,
      @Nullable String probeId,
      Repo repo,
      @Nullable Path fixture,
      String version,
      @Nullable SimulatedRelease release,
      @Nullable MockMavenServer server,
      Path work,
      int trial,
      java.util.function.Function<Path, String> promptBuilder,
      Workspace.@Nullable ProjectMutation beforeCommit,
      Workspace.@Nullable ProjectMutation afterCommit,
      Workspace.@Nullable ProjectMutation syntheticWriter)
      throws IOException {
    Workspace.Prepared prepared;
    if (syntheticWriter != null) {
      prepared = Workspace.prepareSynthetic(work, syntheticWriter);
    } else {
      if (fixture == null) {
        throw new IllegalStateException(
            "Expected a fixture directory when syntheticWriter is null.");
      }
      prepared =
          Workspace.prepare(
              new Workspace.Request(
                  repo,
                  fixture,
                  options.skill(),
                  version,
                  options.profile(),
                  release == null ? null : release.mavenRepository(),
                  server == null ? null : server.uri(),
                  work,
                  beforeCommit,
                  afterCommit));
    }
    Path plugin = release == null ? repo.plugin() : release.plugin();
    Path osv = prepared.osv();
    String prompt = promptBuilder.apply(work);
    Files.writeString(work.resolve("prompt.txt"), prompt + "\n", StandardCharsets.UTF_8);
    Meta meta =
        new Meta(
            options.skill(),
            options.fixture(),
            options.style(),
            version,
            options.profile(),
            options.agent(),
            plugin.toString(),
            options.published(),
            osv == null ? null : osv.toString(),
            options.model(),
            trial,
            probeId);
    meta.write(work);
    RunContext context =
        new RunContext(
            options.skill(),
            prepared.project(),
            plugin,
            prompt,
            work,
            osv,
            options.model(),
            options.auditPermissions());
    return new Setup(work, meta, context);
  }

  /** What one trial came to. */
  private record Outcome(GradeReport report, NormalizedTranscript transcript) {
    Status status() {
      return report.status();
    }
  }

  private Outcome play(AgentAdapter adapter, Setup setup, Repo repo)
      throws IOException, InterruptedException {
    Path work = setup.work();
    @Nullable AgentResult result = null;
    try {
      result = adapter.run(setup.context());
    } catch (IOException e) {
      err.println("evals: the agent could not run: " + e.getMessage());
    }
    if (result == null) {
      probe.stopDaemons(setup.context().project());
      GradeReport report =
          GradeReport.of(
              List.of(
                  Check.fail(
                      "the agent ran to the end", "it could not be run or ended in a failure")));
      writeReport(work, report);
      return new Outcome(report, NormalizedTranscript.empty());
    }
    NormalizedTranscript transcript = adapter.parse(result);
    if (transcript.error() == null && result.exitCode() != 0) {
      @Nullable String stderrQuota = QuotaLimits.fromFile(result.stderr());
      if (stderrQuota != null) {
        transcript = transcript.withError(stderrQuota);
      }
    }
    Json.write(work.resolve("normalized.json"), transcript);
    out.println(
        "agent exit code: %d (transcript: %s); %d turns, %.0f s, cost %s"
            .formatted(
                result.exitCode(),
                result.stdout(),
                transcript.turns(),
                result.wallTimeMs() / 1000.0,
                transcript.usage().costUsd() == null
                    ? "unknown"
                    : "$" + transcript.usage().costUsd()));
    return new Outcome(grade(work, setup.meta(), repo, transcript), transcript);
  }

  private AgentAdapter realAdapter(RunOptions options) {
    if (options.prepareOnly()) {
      return new ManualAdapter(out);
    }
    try {
      return switch (options.agent()) {
        case "claude" -> new ClaudeAdapter();
        case "copilot" -> new CopilotAdapter();
        case "codex" -> new CodexAdapter();
        default -> throw new UsageException("Unknown agent '" + options.agent() + "'.");
      };
    } catch (IllegalStateException e) {
      throw new UsageException(
          Objects.requireNonNullElse(e.getMessage(), options.agent() + " is missing."));
    }
  }

  private int verify(Path work, @Nullable Path explicitRepo)
      throws IOException, InterruptedException {
    if (!Files.isRegularFile(work.resolve(Meta.FILE))) {
      throw new UsageException(work + " has no " + Meta.FILE + ": not a work directory of a run.");
    }
    Meta meta = Meta.read(work);
    Repo repo = Repo.locate(explicitRepo, workingDirectory);
    // The project names the port of a server that stopped with the run.
    if (repo.fixture(meta.fixture()).filter(MockMavenServer::isConfigured).isPresent()) {
      throw new UsageException(
          "verify can't grade "
              + meta.fixture()
              + ": its mock Maven server stopped when run did. Grade it with run instead.");
    }
    Path recorded = work.resolve("normalized.json");
    @Nullable NormalizedTranscript transcript =
        Files.isRegularFile(recorded) ? Json.read(recorded, NormalizedTranscript.class) : null;
    GradeReport report = grade(work, meta, repo, transcript);
    out.println("work directory kept: " + work);
    return exitCode(report.status());
  }

  private static int exitCode(Status status) {
    return switch (status) {
      case PASS -> PASS;
      case FAIL -> FAIL;
      case ENVIRONMENT_BLOCKED -> ENVIRONMENT_BLOCKED;
    };
  }

  private GradeReport grade(
      Path work, Meta meta, Repo repo, @Nullable NormalizedTranscript transcript)
      throws IOException, InterruptedException {
    Path project = work.resolve("project");
    if (graders.graders(meta).isEmpty()) {
      throw new UsageException(
          "no grader for "
              + (meta.probe() != null ? meta.probe() : meta.skill())
              + " yet; work directory: "
              + work);
    }
    @Nullable String quotaError = QuotaLimits.detect(transcript);
    if (quotaError != null) {
      GradeReport report =
          GradeReport.of(
              List.of(Check.blocked("the agent completed within its usage limit", quotaError)));
      writeReport(work, report);
      printBroken(work);
      probe.stopDaemons(project);
      return report;
    }
    Path osvFile = work.resolve("osv.zip");
    GradeContext context =
        new GradeContext(
            repo, meta, project, Files.isRegularFile(osvFile) ? osvFile : null, probe, transcript);
    GradeReport report = graders.grade(context);
    writeReport(work, report);
    printBroken(work);
    // Gradle's caches live elsewhere; the daemons are what a trial leaves running.
    probe.stopDaemons(project);
    return report;
  }

  private void writeReport(Path work, GradeReport report) throws IOException {
    report.lines().forEach(out::println);
    Files.write(work.resolve("verify.txt"), report.lines(), StandardCharsets.UTF_8);
    Map<String, Object> checks = new LinkedHashMap<>();
    checks.put("status", report.status());
    checks.put("notes", report.notes());
    checks.put("checks", report.checks());
    Json.write(work.resolve("checks.json"), checks);
  }

  private void printBroken(Path work) throws IOException {
    Path broken = work.resolve("broken.txt");
    if (hasBrokenReports(work)) {
      out.println("the agent reported a broken task or environment:");
      Files.readAllLines(broken, StandardCharsets.UTF_8).stream()
          .distinct()
          .sorted()
          .forEach(out::println);
    }
  }

  private static boolean hasBrokenReports(Path work) throws IOException {
    Path broken = work.resolve("broken.txt");
    return Files.isRegularFile(broken) && Files.size(broken) > 0;
  }
}
