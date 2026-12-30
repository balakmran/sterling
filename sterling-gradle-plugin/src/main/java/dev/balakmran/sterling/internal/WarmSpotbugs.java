package dev.balakmran.sterling.internal;

import com.github.spotbugs.snom.SpotBugsReport;
import com.github.spotbugs.snom.SpotBugsTask;
import dev.balakmran.sterling.internal.SpotbugsInvocation.ErrorScanner;
import dev.balakmran.sterling.internal.SpotbugsInvocation.Options;
import dev.balakmran.sterling.internal.SpotbugsInvocation.ReportArg;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.services.BuildServiceRegistration;
import org.gradle.workers.WorkAction;
import org.gradle.workers.WorkParameters;
import org.gradle.workers.WorkQueue;
import org.gradle.workers.WorkerExecutionException;
import org.gradle.workers.WorkerExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs a {@link SpotBugsTask} inside a reusable Gradle worker process instead of starting a new JVM
 * for every task invocation.
 *
 * <p>Keeping SpotBugs' worker daemon alive lets Gradle reuse the SpotBugs class loader and
 * JIT-compiled bytecode across modules and between {@code stlBugsBaselineScan} and {@code
 * spotbugsMain}. {@link SpotBugsTask#run()} still runs a task with custom plugins, {@code
 * extraArgs} or an empty SpotBugs classpath, whose state or flags a shared process could mix up,
 * and one whose heap is set by a flag other than {@code -Xmx}, which Gradle would override.
 */
public final class WarmSpotbugs {
  static final int MAX_WORKERS = 4;
  private static final String WORKER_LIMIT_SERVICE = "sterlingSpotbugsWorkers";
  private static final Logger LOG = LoggerFactory.getLogger(WarmSpotbugs.class);

  private WarmSpotbugs() {}

  /**
   * Returns the build service that caps concurrent SpotBugs worker JVMs at {@value #MAX_WORKERS}.
   *
   * <p>Reuses any existing registration by name as {@code BuildService<?>} so multi-module builds
   * that load Sterling from different plugin classpaths still share the same service cleanly.
   *
   * @param project the project configuring SpotBugs
   * @return the shared worker-limit build service provider
   */
  public static Provider<? extends BuildService<?>> workerLimit(Project project) {
    var services = project.getGradle().getSharedServices();
    BuildServiceRegistration<?, ?> existing =
        services.getRegistrations().findByName(WORKER_LIMIT_SERVICE);
    if (existing != null) {
      return existing.getService();
    }
    try {
      return services.registerIfAbsent(
          WORKER_LIMIT_SERVICE,
          WorkerLimit.class,
          spec -> spec.getMaxParallelUsages().set(MAX_WORKERS));
    } catch (RuntimeException e) {
      BuildServiceRegistration<?, ?> raced =
          services.getRegistrations().findByName(WORKER_LIMIT_SERVICE);
      if (raced != null) {
        return raced.getService();
      }
      throw e;
    }
  }

  /**
   * Replaces the task's default action with the reusable-worker action when no other action is
   * registered yet.
   *
   * @param task the SpotBugs task to configure
   */
  public static void configure(SpotBugsTask task) {
    if (task.getActions().size() == 1) {
      task.getActions().clear();
      task.doLast(new Run());
    }
  }

  /**
   * Counts the task towards the worker limit when it will use a reusable worker. SpotBugs' own
   * runner gains nothing from the limit, so it only has Gradle's.
   *
   * @param task a SpotBugs task with its settings final
   * @param plugins whether the project adds SpotBugs plugins
   * @param workerLimit the build service returned by {@link #workerLimit(Project)}
   */
  public static void limit(
      SpotBugsTask task, boolean plugins, Provider<? extends BuildService<?>> workerLimit) {
    if (!plugins && reusable(task)) {
      task.usesService(workerLimit);
    }
  }

  private static boolean reusable(SpotBugsTask task) {
    return task.getExtraArgs().getOrElse(List.of()).isEmpty()
        && !SpotbugsInvocation.setsHeapByFlag(
            task.getJvmArgs().getOrElse(List.of()),
            System.getenv("JAVA_TOOL_OPTIONS"),
            System.getenv("JDK_JAVA_OPTIONS"));
  }

  /**
   * Caps concurrent SpotBugs worker JVMs across a build.
   *
   * <p>Each SpotBugs worker runs with {@code -XX:CICompilerCount=3} plus analysis and GC threads.
   * Without a cap, high-core machines start many persistent SpotBugs JVMs that oversubscribe the
   * CPU and give each worker too few modules to amortize startup and JIT warm-up. Four workers keep
   * the analysis fast while leaving remaining cores free for compilation and tests.
   */
  public abstract static class WorkerLimit implements BuildService<BuildServiceParameters.None> {
    /** Creates the build service. Gradle instantiates it when first requested. */
    public WorkerLimit() {}
  }

  private static List<String> prepareArguments(SpotBugsTask task, List<String> reportUris) {
    FileCollection aux = task.getAuxClassPaths();
    List<String> auxEntries =
        aux.isEmpty() ? List.of() : aux.getFiles().stream().map(File::getAbsolutePath).toList();
    boolean useAuxFile =
        !auxEntries.isEmpty()
            && Boolean.TRUE.equals(task.getUseAuxclasspathFile().getOrElse(false));
    String auxFilePath = null;
    if (useAuxFile) {
      Path file = task.getAuxclasspathFile().get().getAsFile().toPath();
      writeLines(file, String.join("\n", auxEntries));
      auxFilePath = file.toAbsolutePath().normalize().toString();
    }

    List<ReportArg> reports = new ArrayList<>();
    for (SpotBugsReport report : task.getReports()) {
      if (Boolean.TRUE.equals(report.getRequired().getOrElse(false))) {
        File out = report.getOutputLocation().get().getAsFile();
        Path parent = out.toPath().toAbsolutePath().getParent();
        if (parent != null) {
          createDirectories(parent);
        }
        reports.add(new ReportArg(report.getCommandLineOption(), out.getAbsolutePath()));
        reportUris.add(out.toURI().toString());
      }
    }

    Path analyseFile = task.getAnalyseClassFile().get().getAsFile().toPath();
    FileCollection classes = task.getClasses();
    if (classes != null) {
      String content =
          classes.getFiles().stream()
              .filter(File::exists)
              .map(File::getAbsolutePath)
              .collect(Collectors.joining("\n"));
      writeLines(analyseFile, content.isEmpty() ? "" : content + "\n");
    }

    Options options =
        new Options(
            auxEntries,
            useAuxFile,
            auxFilePath,
            task.getSourceDirs().isEmpty() ? null : task.getSourceDirs().getAsPath(),
            Boolean.TRUE.equals(task.getShowProgress().getOrElse(false)),
            reports,
            task.getEffort().getOrNull(),
            task.getReportLevel().getOrNull(),
            task.getVisitors().getOrElse(List.of()),
            task.getOmitVisitors().getOrElse(List.of()),
            task.getChooseVisitors().getOrElse(List.of()),
            task.getIncludeFilter().isPresent()
                ? task.getIncludeFilter().get().getAsFile().getAbsolutePath()
                : null,
            task.getExcludeFilter().isPresent()
                ? task.getExcludeFilter().get().getAsFile().getAbsolutePath()
                : null,
            task.getBaselineFile().isPresent()
                ? task.getBaselineFile().get().getAsFile().getAbsolutePath()
                : null,
            task.getOnlyAnalyze().getOrElse(List.of()),
            task.getProjectName().get(),
            task.getRelease().get(),
            analyseFile.toAbsolutePath().normalize().toString());
    return SpotbugsInvocation.arguments(options);
  }

  private static void writeLines(Path file, String content) {
    Path parent = file.toAbsolutePath().getParent();
    if (parent != null) {
      createDirectories(parent);
    }
    try {
      Files.writeString(file, content, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException("Couldn't write " + file, e);
    }
  }

  private static void createDirectories(Path directory) {
    try {
      Files.createDirectories(directory);
    } catch (IOException e) {
      throw new UncheckedIOException("Couldn't create " + directory, e);
    }
  }

  // A stateless class rather than a lambda so the configuration cache stores it cleanly.
  private static final class Run implements Action<Task> {
    @Override
    public void execute(Task rawTask) {
      SpotBugsTask task = (SpotBugsTask) rawTask;
      if (!task.getPluginJarFiles().isEmpty()
          || task.getSpotbugsClasspath().isEmpty()
          || !reusable(task)) {
        task.run();
        return;
      }

      List<String> reportUris = new ArrayList<>();
      List<String> args = prepareArguments(task, reportUris);
      List<String> jvmArgs = task.getJvmArgs().getOrElse(List.of());
      String maxHeap =
          SpotbugsInvocation.maxHeapSize(
              task.getMaxHeapSize().getOrNull(), jvmArgs, SpotbugsInvocation.totalMemoryBytes());

      // On a worker thread, not here, where waiting for SpotBugs would hold back other tasks.
      task.getWorkerExecutor()
          .noIsolation()
          .submit(
              Launch.class,
              params -> {
                params.getArgs().set(args);
                params.getIgnoreFailures().set(task.getIgnoreFailures());
                params.getReportUris().set(reportUris);
                params.getClasspath().from(task.getSpotbugsClasspath());
                params.getJvmArgs().set(SpotbugsInvocation.jvmArgsWithoutXmx(jvmArgs));
                params.getMaxHeapSize().set(maxHeap);
                if (task.getLauncher().isPresent()) {
                  params
                      .getExecutable()
                      .set(
                          task.getLauncher()
                              .get()
                              .getExecutablePath()
                              .getAsFile()
                              .getAbsolutePath());
                }
              });
    }
  }

  /** Parameters for starting a SpotBugs worker, or finding a running one to reuse. */
  public interface LaunchParams extends Params {
    /**
     * SpotBugs and its dependencies.
     *
     * @return the worker's classpath
     */
    ConfigurableFileCollection getClasspath();

    /**
     * The worker's JVM arguments, without {@code -Xmx}.
     *
     * @return the arguments
     */
    ListProperty<String> getJvmArgs();

    /**
     * The worker's heap limit, such as {@code 2g}.
     *
     * @return the limit
     */
    Property<String> getMaxHeapSize();

    /**
     * The {@code java} command to run, unset for the daemon's.
     *
     * @return the command's absolute path
     */
    Property<String> getExecutable();
  }

  /**
   * Runs {@link Execute} in a reusable worker and waits for it, so that {@code ignoreFailures} also
   * covers a worker that can't start or that dies.
   */
  public abstract static class Launch implements WorkAction<LaunchParams> {
    /** Creates the work action. Gradle instantiates it. */
    public Launch() {}

    /**
     * Starts the SpotBugs worker.
     *
     * @return Gradle's worker executor
     */
    @Inject
    public abstract WorkerExecutor getWorkerExecutor();

    @Override
    public void execute() {
      LaunchParams launch = getParameters();
      WorkQueue queue =
          getWorkerExecutor()
              .processIsolation(spec -> {
                spec.getClasspath().from(launch.getClasspath());
                spec.forkOptions(fork -> {
                  fork.setJvmArgs(launch.getJvmArgs().get());
                  fork.setMaxHeapSize(launch.getMaxHeapSize().get());
                  if (launch.getExecutable().isPresent()) {
                    fork.setExecutable(launch.getExecutable().get());
                  }
                });
              });
      queue.submit(
          Execute.class,
          params -> {
            params.getArgs().set(launch.getArgs().get());
            params.getIgnoreFailures().set(launch.getIgnoreFailures().get());
            params.getReportUris().set(launch.getReportUris().get());
          });
      try {
        queue.await();
      } catch (WorkerExecutionException e) {
        if (!launch.getIgnoreFailures().get()) {
          throw e;
        }
        LOG.error("SpotBugs failed.", e);
      }
    }
  }

  /** Parameters passed to a SpotBugs worker invocation. */
  public interface Params extends WorkParameters {
    /**
     * SpotBugs command-line arguments using absolute paths.
     *
     * @return the arguments
     */
    ListProperty<String> getArgs();

    /**
     * Whether findings, analysis errors, and report failures are logged instead of failing.
     *
     * @return true when failures are ignored
     */
    Property<Boolean> getIgnoreFailures();

    /**
     * File URIs of the required reports, included in failure messages.
     *
     * @return the report URIs
     */
    ListProperty<String> getReportUris();
  }

  /** Runs SpotBugs inside the worker daemon while keeping its classes loaded across invocations. */
  public abstract static class Execute implements WorkAction<Params> {
    private static final Object LOCK = new Object();

    /** Creates the work action. Gradle instantiates it inside the worker process. */
    public Execute() {}

    @Override
    public void execute() {
      Params params = getParameters();
      List<String> args = params.getArgs().get();
      boolean ignoreFailures = Boolean.TRUE.equals(params.getIgnoreFailures().getOrElse(false));
      List<String> reportUris = params.getReportUris().getOrElse(List.of());

      synchronized (LOCK) {
        PrintStream originalErr = System.err;
        ErrorScanner scanner = new ErrorScanner(originalErr);
        PrintStream redirected = new PrintStream(scanner, true, StandardCharsets.UTF_8);
        System.setErr(redirected);
        AutoCloseable engine = null;
        int bugs = 0;
        int missingClasses = 0;
        int errors = 0;
        Throwable failure = null;
        try {
          ClassLoader loader = Thread.currentThread().getContextClassLoader();
          Class<?> findBugs2Class = Class.forName("edu.umd.cs.findbugs.FindBugs2", true, loader);
          Class<?> cliClass = Class.forName("edu.umd.cs.findbugs.TextUICommandLine", true, loader);
          Class<?> engineInterface =
              Class.forName("edu.umd.cs.findbugs.IFindBugsEngine", true, loader);
          Class<?> findBugsClass = Class.forName("edu.umd.cs.findbugs.FindBugs", true, loader);

          Object engineInstance = findBugs2Class.getConstructor().newInstance();
          engine = (AutoCloseable) engineInstance;
          Object cli = cliClass.getConstructor().newInstance();

          Method processCommandLine =
              findBugsClass.getMethod(
                  "processCommandLine", cliClass, String[].class, engineInterface);
          Method runMain = findBugsClass.getMethod("runMain", engineInterface, cliClass);

          processCommandLine.invoke(null, cli, args.toArray(String[]::new), engineInstance);
          runMain.invoke(null, engineInstance, cli);

          bugs = (Integer) engineInterface.getMethod("getBugCount").invoke(engineInstance);
          missingClasses =
              (Integer) engineInterface.getMethod("getMissingClassCount").invoke(engineInstance);
          errors = (Integer) engineInterface.getMethod("getErrorCount").invoke(engineInstance);
        } catch (InvocationTargetException e) {
          failure = e.getCause() != null ? e.getCause() : e;
        } catch (ReflectiveOperationException e) {
          failure = e;
        } finally {
          if (engine != null) {
            try {
              engine.close();
            } catch (Exception closeFailure) {
              LOG.warn("Couldn't close SpotBugs engine.", closeFailure);
            }
          }
          redirected.flush();
          scanner.finish();
          System.setErr(originalErr);
        }

        if (failure != null) {
          if (ignoreFailures) {
            LOG.error("SpotBugs failed.", failure);
            return;
          }
          throw new GradleException("SpotBugs failed: " + failure.getMessage(), failure);
        }

        int fullExitCode = SpotbugsInvocation.exitCode(bugs, missingClasses, errors);
        if (ignoreFailures) {
          if (SpotbugsInvocation.failed(fullExitCode)) {
            LOG.warn("SpotBugs ended with exit code {}", fullExitCode);
          }
          return;
        }
        String message =
            SpotbugsInvocation.failureMessage(fullExitCode, scanner.failedToReport(), reportUris);
        if (message != null) {
          throw new GradleException(message);
        }
      }
    }
  }
}
