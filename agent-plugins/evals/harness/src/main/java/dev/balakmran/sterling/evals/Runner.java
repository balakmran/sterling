package dev.balakmran.sterling.evals;

import dev.balakmran.sterling.evals.agent.AgentAdapter;
import dev.balakmran.sterling.evals.agent.AgentResult;
import dev.balakmran.sterling.evals.agent.ClaudeAdapter;
import dev.balakmran.sterling.evals.agent.ManualAdapter;
import dev.balakmran.sterling.evals.agent.RunContext;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.GraderRegistry;
import dev.balakmran.sterling.evals.grade.GradleProbe;
import dev.balakmran.sterling.evals.grade.Status;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.workspace.SimulatedRelease;
import dev.balakmran.sterling.evals.workspace.Trees;
import dev.balakmran.sterling.evals.workspace.Workspace;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Carries out the commands: sets a run up, plays the agent, grades the result and reports it.
 *
 * <p>Exit codes: 0 when every check passed, 1 when one failed, 2 for a usage error or a part not
 * built yet, 3 when nothing failed but the environment blocked a check.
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

  /**
   * Creates a runner.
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
    this.out = out;
    this.err = err;
    this.workingDirectory = workingDirectory;
    this.graders = graders;
    this.probe = probe;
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
        case Command.Verify verify -> verify(verify.work(), verify.repo());
        case Command.Compare compare -> notImplemented("compare");
      };
    } catch (UsageException | IllegalArgumentException e) {
      err.println("evals: " + e.getMessage());
      return USAGE;
    } catch (IOException e) {
      err.println("evals: " + e.getMessage());
      return FAIL;
    }
  }

  private int notImplemented(String what) {
    err.println("evals: " + what + " is not implemented yet.");
    return USAGE;
  }

  private int run(RunOptions options) throws IOException, InterruptedException {
    Repo repo = Repo.locate(options.repo(), workingDirectory);
    Path fixture =
        repo.fixture(options.fixture())
            .orElseThrow(() -> new UsageException("no fixture '" + options.fixture() + "'."));
    if (options.trials() > 1) {
      return notImplemented("--trials above 1");
    }
    AgentAdapter adapter = options.prepareOnly() ? new ManualAdapter(out) : adapterFor(options);
    String version = options.version() != null ? options.version() : repo.version();

    Path work = Files.createTempDirectory("sterling-eval");
    out.println("work directory: " + work);
    @Nullable SimulatedRelease release = null;
    if (!options.published()) {
      release = SimulatedRelease.create(repo, work, version);
      out.println("publishing Sterling " + version + " to a throwaway repository...");
      release.publish(work);
    }
    Workspace.Prepared prepared =
        Workspace.prepare(
            new Workspace.Request(
                repo,
                fixture,
                options.skill(),
                version,
                options.profile(),
                release == null ? null : release.mavenRepository(),
                work));
    Path plugin = release == null ? repo.plugin() : release.plugin();
    Path osv = prepared.osv();
    String prompt =
        Prompts.build(
            options.skill(),
            options.fixture(),
            options.style(),
            release == null ? null : release.root(),
            work);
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
            1);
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
    out.println(
        adapter.headless()
            ? "running " + adapter.name() + " on " + options.fixture() + " with " + options.skill()
            : "prepared " + options.fixture() + " for " + options.skill());
    AgentResult result = adapter.run(context);
    if (!adapter.headless()) {
      return PASS;
    }
    NormalizedTranscript transcript = adapter.parse(result);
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
    return grade(work, meta, repo, transcript, options.keep());
  }

  private AgentAdapter adapterFor(RunOptions options) {
    if (!options.agent().equals("claude")) {
      throw new UsageException("no headless runner for '" + options.agent() + "' yet.");
    }
    try {
      return new ClaudeAdapter();
    } catch (IllegalStateException e) {
      throw new UsageException(Objects.requireNonNullElse(e.getMessage(), "claude is missing."));
    }
  }

  private int verify(Path work, @Nullable Path explicitRepo)
      throws IOException, InterruptedException {
    if (!Files.isRegularFile(work.resolve(Meta.FILE))) {
      throw new UsageException(work + " has no " + Meta.FILE + ": not a work directory of a run.");
    }
    Meta meta = Meta.read(work);
    Repo repo = Repo.locate(explicitRepo, workingDirectory);
    Path recorded = work.resolve("normalized.json");
    @Nullable NormalizedTranscript transcript =
        Files.isRegularFile(recorded) ? Json.read(recorded, NormalizedTranscript.class) : null;
    return grade(work, meta, repo, transcript, true);
  }

  private int grade(
      Path work, Meta meta, Repo repo, @Nullable NormalizedTranscript transcript, boolean keep)
      throws IOException, InterruptedException {
    Path project = work.resolve("project");
    if (graders.graders(meta.skill()).isEmpty()) {
      err.println("evals: no grader for " + meta.skill() + " yet; work directory kept: " + work);
      return USAGE;
    }
    Path osvFile = work.resolve("osv.zip");
    GradeContext context =
        new GradeContext(
            repo, meta, project, Files.isRegularFile(osvFile) ? osvFile : null, probe, transcript);
    GradeReport report = graders.grade(context);
    report.lines().forEach(out::println);
    Files.write(work.resolve("verify.txt"), report.lines(), StandardCharsets.UTF_8);
    Map<String, Object> checks = new LinkedHashMap<>();
    checks.put("status", report.status());
    checks.put("notes", report.notes());
    checks.put("checks", report.checks());
    Json.write(work.resolve("checks.json"), checks);
    printBroken(work);
    // Gradle's caches live elsewhere; the daemons are what a run leaves running.
    probe.stopDaemons(project);

    boolean broken = hasBrokenReports(work);
    boolean passed = report.status() == Status.PASS;
    if (passed && !keep && !broken) {
      Trees.delete(work);
      out.println("PASS");
    } else {
      out.println("work directory kept: " + work);
    }
    return switch (report.status()) {
      case PASS -> PASS;
      case FAIL -> FAIL;
      case ENVIRONMENT_BLOCKED -> ENVIRONMENT_BLOCKED;
    };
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
