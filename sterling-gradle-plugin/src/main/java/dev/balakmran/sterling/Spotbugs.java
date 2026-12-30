package dev.balakmran.sterling;

import static dev.balakmran.sterling.Flags.whenOn;

import com.github.spotbugs.snom.Confidence;
import com.github.spotbugs.snom.Effort;
import com.github.spotbugs.snom.SpotBugsExtension;
import com.github.spotbugs.snom.SpotBugsTask;
import dev.balakmran.sterling.internal.FileErrors;
import dev.balakmran.sterling.internal.GeneratedClassesTask;
import dev.balakmran.sterling.internal.SpotbugsBaselineTask;
import dev.balakmran.sterling.internal.SpotbugsFilterTask;
import dev.balakmran.sterling.internal.SpotbugsSummaryTask;
import dev.balakmran.sterling.internal.SterlingInfoTask;
import dev.balakmran.sterling.internal.Troubleshooting;
import dev.balakmran.sterling.internal.WarmSpotbugs;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.file.RegularFile;
import org.gradle.api.logging.Logger;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.language.base.plugins.LifecycleBasePlugin;

/**
 * Configures SpotBugs on the main classes for {@code stlBugs}.
 *
 * <p>Sterling applies {@code com.github.spotbugs-base}, which creates no tasks and doesn't attach
 * to {@code check}, and registers {@code spotbugsMain} itself. Test classes aren't analysed. The
 * exclude filter is Sterling's default merged with the project's own, plus every class compiled
 * from generated sources, as listed by {@code stlGeneratedClasses}, written by {@code
 * stlSpotbugsFilter}. When {@code spotbugsMain} runs, {@code stlBugsSummary} prints its findings on
 * the console, unless {@code spotbugs.newCodeFrom} is set ({@link NewCode}). {@code
 * spotbugs.enabled} decides whether {@code stlBugs} runs {@code spotbugsMain}; the task itself
 * always exists.
 */
final class Spotbugs {
  static final String TASK = "spotbugsMain";

  /**
   * The JVM arguments SpotBugs runs with unless the project sets its own {@code jvmArgs}.
   *
   * <p>It runs in its own JVM, which macOS would otherwise give a Dock icon and focus. It analyses
   * on one thread, but on a machine with many CPUs the JVM compiles its code on a dozen more,
   * taking CPU time from the tests that run beside it. Three compiler threads are what the JVM
   * picks on four CPUs. The number is fixed because the arguments are part of the build cache key.
   */
  static final List<String> JVM_ARGS = List.of("-Djava.awt.headless=true", "-XX:CICompilerCount=3");

  static final String FILTER_TASK = "stlSpotbugsFilter";
  static final String SUMMARY_TASK = "stlBugsSummary";
  static final String BASELINE_SCAN = "stlBugsBaselineScan";
  static final String DEFAULT_FILTER = "spotbugs-exclude.xml";

  /**
   * The full SpotBugs plugin, which registers {@code spotbugsMain} and {@code spotbugsTest} and
   * attaches them to {@code check}: both Sterling's job.
   */
  static final String FULL_PLUGIN = "com.github.spotbugs";

  /** Why a project can't apply {@link #FULL_PLUGIN} as well as Sterling, and what to do. */
  static final String FULL_PLUGIN_MESSAGE =
      Troubleshooting.FULL_SPOTBUGS_PLUGIN.after(
          "Sterling applies SpotBugs itself, with com.github.spotbugs-base, and registers spotbugsMain."
              + " Remove the com.github.spotbugs plugin; spotbugs { } settings keep working.");

  /** The configuration SpotBugs' plugin takes extra detectors from. */
  private static final String PLUGINS = "spotbugsPlugins";

  private Spotbugs() {}

  /**
   * Applies and configures SpotBugs, and connects {@code spotbugsMain} to {@code stlBugs}.
   *
   * @param project a project with the {@code java} plugin applied
   * @param sterling the project's {@code sterling} extension
   * @param generated {@code stlGeneratedClasses}, whose list the filter excludes
   */
  static void configure(
      Project project, SterlingExtension sterling, TaskProvider<GeneratedClassesTask> generated) {
    project.getPluginManager().apply("com.github.spotbugs-base");
    SpotBugsExtension extension = project.getExtensions().getByType(SpotBugsExtension.class);
    extension.getToolVersion().convention(ToolVersions.get("spotbugs"));
    // Conventions on SpotBugs' own extension, so a project's spotbugs { } or task setting wins.
    SpotbugsSettings settings = sterling.getSpotbugs();
    extension.getEffort().convention(settings.getEffort().map(Spotbugs::effort));
    extension.getReportLevel().convention(settings.getReportLevel().map(Spotbugs::confidence));
    extension.getBaselineFile().convention(settings.getBaselineFile());
    extension.getJvmArgs().convention(JVM_ARGS);

    TaskContainer tasks = project.getTasks();
    SourceSet main = project.getExtensions().getByType(SourceSetContainer.class).getByName("main");
    var filter =
        tasks.register(
            FILTER_TASK,
            SpotbugsFilterTask.class,
            task -> {
              // No group: an internal step, so `tasks --group sterling` lists only what to run.
              task.setDescription("Merges Sterling's SpotBugs exclude filter with the project's.");
              task.getSterlingFilter().set(defaultFilter());
              task.getConsumerFilter().set(sterling.getSpotbugs().getExcludeFilter());
              task.getGeneratedClasses().set(generated.flatMap(GeneratedClassesTask::getClassList));
              task.getMergedFilter()
                  .set(
                      project
                          .getLayout()
                          .getBuildDirectory()
                          .file("sterling/spotbugs-exclude.xml"));
            });

    var spotbugsMain =
        tasks.register(
            TASK,
            SpotBugsTask.class,
            task -> {
              // SpotBugs' own group for it, so the sterling group lists only stl* tasks.
              task.setGroup(LifecycleBasePlugin.VERIFICATION_GROUP);
              task.setDescription("Analyzes the main classes with SpotBugs.");
              analyseMain(task, main, filter);
              for (String format : List.of("html", "xml", "sarif")) {
                task.getReports().create(format, report -> report.getRequired().set(true));
              }
              // A fresh baseline from the same build is the one checked.
              task.mustRunAfter(SterlingPlugin.BUGS_BASELINE);
              WarmSpotbugs.configure(task);
            });

    for (String format : List.of("xml", "sarif")) {
      SterlingPlugin.reportToInfo(
          project,
          SterlingInfoTask::getSpotbugsReports,
          format,
          spotbugsMain.flatMap(task -> task.getReports().getByName(format).getOutputLocation()));
    }

    var summary =
        tasks.register(
            SUMMARY_TASK,
            SpotbugsSummaryTask.class,
            task -> {
              // Internal: no group, so tasks lists only the stl* tasks people run.
              task.setDescription("Prints spotbugsMain's findings on the console.");
              task.onlyIf("the XML report exists", SpotbugsSummaryTask.reportExists());
              // No task dependency: spotbugsMain failing must not stop its summary.
              task.getXmlReport().set(project.provider(() -> report(spotbugsMain, "xml")));
              task.getHtmlReport().set(project.provider(() -> report(spotbugsMain, "html")));
              task.mustRunAfter(spotbugsMain);
              task.getSourceDirectories().from(main.getJava().getSourceDirectories());
              task.getRootDirectory()
                  .set(project.getIsolated().getRootProject().getProjectDirectory());
            });
    // stlBugsNewCode prints the findings that count instead, while it has work.
    Provider<Boolean> summarized =
        sterling
            .getSpotbugs()
            .getEnabled()
            .zip(NewCode.bugsActive(sterling), (on, newCodeOnly) -> on && !newCodeOnly);
    spotbugsMain.configure(
        task -> task.finalizedBy(whenOn(project.getProviders(), summarized, summary)));

    tasks
        .named(SterlingPlugin.BUGS)
        .configure(task ->
            task.dependsOn(
                whenOn(project.getProviders(), sterling.getSpotbugs().getEnabled(), spotbugsMain)));

    NewCode.configureBugs(project, sterling, main, spotbugsMain);
    configureBaseline(project, sterling, extension, main, filter);
    limitWorkers(project);
    warnAboutIgnoredFilter(project, extension, settings, filter);
  }

  /**
   * Warns when the project's exclude filter is in SpotBugs' own {@code spotbugs} block only, where
   * Sterling's SpotBugs tasks don't read it: their filter is the one Sterling merges.
   *
   * <p>A project that sets Sterling's setting too isn't warned: a SpotBugs task it registers
   * itself, such as one for the tests, does read SpotBugs' own. Nor is one that gives the task a
   * filter directly, or a build that runs neither task. A configuration cache hit doesn't repeat
   * the warning.
   *
   * @param project the project
   * @param extension SpotBugs' extension
   * @param settings Sterling's SpotBugs settings
   * @param filter {@code stlSpotbugsFilter}, which merges the filter
   */
  private static void warnAboutIgnoredFilter(
      Project project,
      SpotBugsExtension extension,
      SpotbugsSettings settings,
      TaskProvider<SpotbugsFilterTask> filter) {
    // Taken out here: the listener must not hold on to the project.
    Provider<RegularFile> own = extension.getExcludeFilter();
    Provider<RegularFile> sterlings = settings.getExcludeFilter();
    Provider<RegularFile> merged = filter.flatMap(SpotbugsFilterTask::getMergedFilter);
    var main = project.getTasks().named(TASK, SpotBugsTask.class);
    var scan = project.getTasks().named(BASELINE_SCAN, SpotBugsTask.class);
    String mainPath = project.absoluteProjectPath(TASK);
    String scanPath = project.absoluteProjectPath(BASELINE_SCAN);
    String name = project.getDisplayName();
    Logger logger = project.getLogger();
    project
        .getGradle()
        .getTaskGraph()
        .whenReady(graph -> {
          boolean checks = graph.hasTask(mainPath);
          boolean scans = graph.hasTask(scanPath);
          if (!checks && !scans) {
            return;
          }
          if (!isSet(own) || isSet(sterlings) || sameFile(own, merged)) {
            return;
          }
          // Each on its own: a project may have set the filter on one of the two tasks only.
          if (checks && sameFile(main.get().getExcludeFilter(), merged)) {
            logger.warn("Warning: " + ignoredFilterMessage(SterlingPlugin.BUGS, name));
          }
          if (scans && sameFile(scan.get().getExcludeFilter(), merged)) {
            logger.warn("Warning: " + ignoredFilterMessage(SterlingPlugin.BUGS_BASELINE, name));
          }
        });
  }

  // Once the settings are final: they decide whether a task uses a reusable worker.
  private static void limitWorkers(Project project) {
    var workerLimit = WarmSpotbugs.workerLimit(project);
    var plugins = project.getConfigurations().named(PLUGINS).map(Configuration::getAllDependencies);
    var tasks = project.getTasks();
    for (String name : List.of(TASK, BASELINE_SCAN)) {
      var task = tasks.named(name, SpotBugsTask.class);
      String path = project.absoluteProjectPath(name);
      project
          .getGradle()
          .getTaskGraph()
          .whenReady(graph -> {
            if (graph.hasTask(path)) {
              WarmSpotbugs.limit(task.get(), !plugins.get().isEmpty(), workerLimit);
            }
          });
    }
  }

  // Gradle won't look into a value made from a task's output before the task ran, but it is set.
  private static boolean isSet(Provider<RegularFile> file) {
    try {
      return file.isPresent();
    } catch (RuntimeException e) {
      return true;
    }
  }

  // False when either isn't known yet: a warning isn't worth failing the build for.
  private static boolean sameFile(Provider<RegularFile> one, Provider<RegularFile> other) {
    try {
      return one.isPresent() && one.get().getAsFile().equals(other.get().getAsFile());
    } catch (RuntimeException e) {
      return false;
    }
  }

  /**
   * Why SpotBugs' own {@code excludeFilter} has no effect, and what to do about it.
   *
   * @param task the task that ignores it, {@code stlBugs} or {@code stlBugsBaseline}
   * @param project the project's display name, such as {@code project ':api'}
   * @return the message
   */
  static String ignoredFilterMessage(String task, String project) {
    return Troubleshooting.IGNORED_FILTER.after(
        task
            + " ignores spotbugs { excludeFilter } in "
            + project
            + ", because Sterling gives SpotBugs a filter of its own. Move the setting to"
            + " sterling { spotbugs { excludeFilter } }, which adds to Sterling's filter.");
  }

  // The settings spotbugsMain and stlBugsBaselineScan share, so a baseline matches what's checked.
  private static void analyseMain(
      SpotBugsTask task, SourceSet main, TaskProvider<SpotbugsFilterTask> filter) {
    task.getClassDirs().from(main.getOutput().getClassesDirs());
    task.getSourceDirs().from(main.getAllSource().getSourceDirectories());
    task.getAuxClassPaths().from(main.getCompileClasspath());
    task.getExcludeFilter().set(filter.flatMap(SpotbugsFilterTask::getMergedFilter));
  }

  private static void configureBaseline(
      Project project,
      SterlingExtension sterling,
      SpotBugsExtension extension,
      SourceSet main,
      TaskProvider<SpotbugsFilterTask> filter) {
    var tasks = project.getTasks();
    Provider<RegularFile> raw =
        project.getLayout().getBuildDirectory().file("sterling/spotbugs-baseline.xml");
    var scan =
        tasks.register(
            BASELINE_SCAN,
            SpotBugsTask.class,
            task -> {
              // Internal: no group, so tasks lists only the stl* tasks people run. SpotBugsTask
              // puts itself in verification, so this takes it out.
              task.setGroup(null);
              task.setDescription(
                  "Analyzes the main classes with SpotBugs, without the baseline, for"
                      + " stlBugsBaseline.");
              analyseMain(task, main, filter);
              // Empty, not null: set(null) brings back the extension's baseline, hiding findings.
              task.getBaselineFile().set(project.getObjects().fileProperty());
              task.setIgnoreFailures(true);
              task.getReports()
                  .create(
                      "xml",
                      report -> {
                        report.getRequired().set(true);
                        report.getOutputLocation().set(raw);
                      });
              WarmSpotbugs.configure(task);
              // Run directly, it still needs a baseline to have somewhere to write.
              task.doFirst(SpotbugsBaselineTask.requiresBaseline(extension.getBaselineFile()));
            });
    // Without a baseline nothing compiles or runs: stlBugsBaseline fails at once, naming it.
    Provider<Boolean> scanned =
        sterling
            .getSpotbugs()
            .getEnabled()
            .zip(extension.getBaselineFile().map(file -> true).orElse(false), Boolean::logicalAnd);
    tasks
        .named(SterlingPlugin.BUGS_BASELINE, SpotbugsBaselineTask.class)
        .configure(task -> {
          task.getJavaApplied().set(true);
          task.getRawReport().set(raw);
          task.getClassDirectories().from(main.getOutput().getClassesDirs());
          task.getBaselineFile().set(extension.getBaselineFile());
          task.getRootDirectory().set(project.getIsolated().getRootProject().getProjectDirectory());
          task.dependsOn(whenOn(project.getProviders(), scanned, scan));
        });
  }

  /**
   * One of {@code spotbugsMain}'s report locations, read without making the reader depend on it.
   *
   * @param task {@code spotbugsMain}
   * @param format the report's format, such as {@code xml}
   * @return the report's location
   */
  static RegularFile report(TaskProvider<SpotBugsTask> task, String format) {
    return task.get().getReports().getByName(format).getOutputLocation().get();
  }

  /**
   * The reports a SpotBugs task has to write.
   *
   * @param task the task
   * @return the files of its required reports
   */
  static List<File> requiredReports(TaskProvider<SpotBugsTask> task) {
    return task.get().getReports().stream()
        .filter(report -> report.getRequired().get())
        .map(report -> report.getOutputLocation().get().getAsFile())
        .toList();
  }

  /**
   * SpotBugs' effort level for Sterling's.
   *
   * @param effort Sterling's effort level
   * @return the SpotBugs plugin's level of the same name
   */
  static Effort effort(SpotbugsSettings.Effort effort) {
    return Effort.valueOf(effort.name());
  }

  /**
   * SpotBugs' report level for Sterling's.
   *
   * @param confidence Sterling's report level
   * @return the SpotBugs plugin's level of the same name
   */
  static Confidence confidence(SpotbugsSettings.Confidence confidence) {
    return Confidence.valueOf(confidence.name());
  }

  /**
   * Reads Sterling's default exclude filter from the plugin jar.
   *
   * @return the filter's XML
   */
  static String defaultFilter() {
    try (InputStream in = Spotbugs.class.getResourceAsStream(DEFAULT_FILTER)) {
      if (in == null) {
        throw new IllegalStateException(
            "Sterling's " + DEFAULT_FILTER + " is missing from the jar.");
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read Sterling's " + DEFAULT_FILTER + " from the jar", e);
    }
  }
}
