package dev.balakmran.sterling;

import static dev.balakmran.sterling.internal.ToolchainCheckTask.MIN_JAVA;

import dev.balakmran.sterling.internal.GeneratedPaths;
import dev.balakmran.sterling.internal.SpotbugsBaselineTask;
import dev.balakmran.sterling.internal.SterlingInfoTask;
import dev.balakmran.sterling.internal.ToolchainCheckTask;
import dev.balakmran.sterling.internal.Troubleshooting;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.JavaVersion;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.file.RegularFile;
import org.gradle.api.plugins.BasePlugin;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.language.base.plugins.LifecycleBasePlugin;

/**
 * The Sterling plugin, {@code dev.balakmran.sterling}.
 *
 * <p>When applied, it:
 *
 * <ol>
 *   <li>fails straight away if Gradle itself runs on a JDK below 21, because google-java-format
 *       runs inside the Gradle daemon;
 *   <li>applies Gradle's {@code base} plugin, creates the {@code sterling} extension with each
 *       setting's profile default, and registers the tasks in the {@code sterling} group;
 *   <li>once the {@code java} plugin is applied, before or after Sterling, applies and configures
 *       Spotless, Error Prone, JaCoCo and SpotBugs, connects them to the {@code stl*} tasks, and
 *       adds {@code stlToolchainCheck}, which fails {@code compileJava} on a toolchain below Java
 *       21.
 * </ol>
 *
 * <p>The tasks:
 *
 * <ul>
 *   <li>{@code stlFmt} formats sources, and {@code stlFix} applies Error Prone's fixes and then
 *       formats; they're the only tasks that change sources.
 *   <li>{@code stlFmtCheck}, {@code stlLint}, {@code stlBugs} and {@code stlCov} verify formatting,
 *       compile-time analysis, bytecode analysis and coverage.
 *   <li>{@code stlCheck} runs those four, and is the task {@code check} depends on.
 *   <li>{@code stlInfo} prints the resolved configuration.
 * </ul>
 *
 * <p>Without {@code java}, the tools stay inactive, the tasks have nothing to run and nothing
 * fails. Sterling never applies {@code java} itself.
 */
public class SterlingPlugin implements Plugin<Project> {
  static final String EXTENSION = "sterling";
  static final String GROUP = "sterling";
  static final String FMT = "stlFmt";
  static final String FIX = "stlFix";
  static final String FMT_CHECK = "stlFmtCheck";
  static final String LINT = "stlLint";
  static final String BUGS = "stlBugs";
  static final String BUGS_BASELINE = "stlBugsBaseline";
  // The names before 0.9.0: deprecated aliases, removed in a later minor release.
  static final String OLD_BUGS = "stlSec";
  static final String OLD_BUGS_BASELINE = "stlSecBaseline";
  static final String COV = "stlCov";
  static final String CHECK = "stlCheck";
  static final String INFO = "stlInfo";
  static final String TOOLCHAIN_CHECK = "stlToolchainCheck";
  // The default of coverage.newCodeFrom, so CI can pass the pull request's base.
  static final String NEW_CODE_PROPERTY = "sterling.coverage.newCodeFrom";
  static final String JAVA_NOT_APPLIED = "not active (java plugin not applied)";

  /** Creates the plugin. Gradle instantiates it when a build applies the plugin ID. */
  public SterlingPlugin() {}

  @Override
  public void apply(Project project) {
    checkDaemonJvm(JavaVersion.current());
    // Runs now if the full SpotBugs plugin is already applied, else whenever it is.
    project
        .getPluginManager()
        .withPlugin(
            Spotbugs.FULL_PLUGIN,
            plugin -> {
              throw new GradleException(Spotbugs.FULL_PLUGIN_MESSAGE);
            });
    project.getPluginManager().apply(BasePlugin.class);
    SterlingExtension sterling = project.getExtensions().create(EXTENSION, SterlingExtension.class);
    applyConventions(sterling, project.getProviders());
    var stlCheck = registerLifecycleTasks(project.getTasks());
    registerBugsBaseline(project.getTasks(), sterling);
    registerAlias(project.getTasks(), OLD_BUGS, BUGS);
    registerAlias(project.getTasks(), OLD_BUGS_BASELINE, BUGS_BASELINE);
    registerInfoTask(project, sterling);
    UnsupportedModules.warn(project);
    // Sterling owns check: only the gate attaches to it, and only while attachToCheck is on.
    project
        .getTasks()
        .named(LifecycleBasePlugin.CHECK_TASK_NAME)
        .configure(check ->
            check.dependsOn(
                Flags.whenOn(project.getProviders(), sterling.getAttachToCheck(), stlCheck)));
    project.getPluginManager().withPlugin("java", java -> configureJava(project, sterling));
  }

  /**
   * Fails when the Gradle daemon runs on a JDK below Sterling's floor.
   *
   * <p>google-java-format runs inside the daemon and needs JDK 21. The message tells the user how
   * to move the daemon to a newer JDK.
   *
   * @param current the daemon's Java version
   * @throws GradleException if {@code current} is below Java 21
   */
  static void checkDaemonJvm(JavaVersion current) {
    if (Integer.parseInt(current.getMajorVersion()) < MIN_JAVA) {
      throw new GradleException(
          Troubleshooting.DAEMON_JVM.after(
              "Sterling requires Gradle to run on JDK "
                  + MIN_JAVA
                  + "+ (found "
                  + current.getMajorVersion()
                  + "). Run ./gradlew updateDaemonJvm --jvm-version="
                  + MIN_JAVA
                  + ", or point JAVA_HOME at JDK "
                  + MIN_JAVA
                  + "+."));
    }
  }

  private static void applyConventions(SterlingExtension sterling, ProviderFactory providers) {
    var profile = sterling.getProfile();
    profile.convention(
        providers.gradleProperty(Profile.PROPERTY).map(Profile::parse).orElse(Profile.STANDARD));
    sterling.getAttachToCheck().convention(profile.map(p -> p.attachToCheck));
    sterling.getFormat().getEnabled().convention(true);
    sterling.getFormat().getStyle().convention(FormatSettings.Style.GOOGLE);
    sterling.getFormat().getFormatAnnotations().convention(false);
    sterling.getErrorProne().getEnabled().convention(true);
    sterling.getErrorProne().getWarningsAsErrors().convention(profile.map(p -> p.warningsAsErrors));
    sterling.getErrorProne().getErrorsAsWarnings().convention(profile.map(p -> p.errorsAsWarnings));
    sterling.getErrorProne().getPatchChecks().convention(ErrorProne.DEFAULT_PATCH_CHECKS);
    sterling.getNullAway().getEnabled().convention(true);
    sterling.getNullAway().getJspecifyMode().convention(profile.map(p -> p.jspecifyMode));
    // Opt-in in every profile: turning it on fails each class in a package not marked yet.
    sterling.getNullAway().getRequireExplicitNullMarking().convention(false);
    sterling.getSpotbugs().getEnabled().convention(profile.map(p -> p.spotbugs));
    sterling.getSpotbugs().getEffort().convention(profile.map(p -> p.effort));
    sterling.getSpotbugs().getReportLevel().convention(profile.map(p -> p.reportLevel));
    sterling.getCoverage().getEnabled().convention(profile.map(p -> p.coverage));
    sterling.getCoverage().getInstruction().convention(profile.map(p -> p.instruction));
    sterling.getCoverage().getBranch().convention(profile.map(p -> p.branch));
    // Checked here, so an empty value names the property and not a setting it feeds.
    Provider<String> newCodeFrom =
        Validation.notEmpty(providers.gradleProperty(NewCode.PROPERTY), "newCodeFrom");
    sterling.getErrorProne().getNewCodeFrom().convention(newCodeFrom);
    sterling.getSpotbugs().getNewCodeFrom().convention(newCodeFrom);
    sterling
        .getCoverage()
        .getNewCodeFrom()
        .convention(providers.gradleProperty(NEW_CODE_PROPERTY).orElse(newCodeFrom));
  }

  // Tool configuration adds each task's dependencies; these only define the gate's shape.
  private static TaskProvider<Task> registerLifecycleTasks(TaskContainer tasks) {
    lifecycle(tasks, FMT, "Formats Java sources with google-java-format.");
    lifecycle(
        tasks, FIX, "Applies Error Prone's fixes to the sources, then formats them. Changes code.");
    var fmtCheck = lifecycle(tasks, FMT_CHECK, "Verifies Java sources are formatted.");
    var lint = lifecycle(tasks, LINT, "Compiles Java sources with Error Prone and NullAway.");
    var bugs = lifecycle(tasks, BUGS, "Analyzes bytecode with SpotBugs.");
    var cov = lifecycle(tasks, COV, "Verifies test coverage against the thresholds.");
    var check = lifecycle(tasks, CHECK, "Runs the tests and every enabled Sterling verification.");
    check.configure(task -> task.dependsOn(fmtCheck, lint, bugs, cov));
    return check;
  }

  // Registered without java too, so a bare stlBugsBaseline from the root skips such modules.
  private static void registerBugsBaseline(TaskContainer tasks, SterlingExtension sterling) {
    tasks.register(
        BUGS_BASELINE,
        SpotbugsBaselineTask.class,
        task -> {
          task.setGroup(GROUP);
          task.setDescription(
              "Writes every SpotBugs finding to spotbugs.baselineFile. Changes a file.");
          task.getJavaApplied().convention(false);
          task.onlyIf("the java plugin is applied", Flags.onlyIf(task.getJavaApplied()));
          task.onlyIf("SpotBugs is enabled", Flags.onlyIf(sterling.getSpotbugs().getEnabled()));
        });
  }

  // A renamed task's old name: runs the new task, then says which one to use.
  private static void registerAlias(TaskContainer tasks, String name, String replacement) {
    tasks.register(
        name,
        task -> {
          // No group, so `tasks --group sterling` lists only the new name.
          task.setDescription("Deprecated: use " + replacement + ".");
          task.dependsOn(replacement);
          task.doLast(new WarnRenamed(replacement));
        });
  }

  // A class rather than a lambda, so the configuration cache can store it.
  private static final class WarnRenamed implements Action<Task> {
    private final String replacement;

    WarnRenamed(String replacement) {
      this.replacement = replacement;
    }

    @Override
    public void execute(Task task) {
      task.getLogger()
          .warn(
              "{} is deprecated and will be removed in a later Sterling release. Run {} instead.",
              task.getPath(),
              replacement);
    }
  }

  private static TaskProvider<Task> lifecycle(
      TaskContainer tasks, String name, String description) {
    return tasks.register(
        name,
        task -> {
          task.setGroup(GROUP);
          task.setDescription(description);
        });
  }

  private static void registerInfoTask(Project project, SterlingExtension sterling) {
    File projectDir = project.getProjectDir();
    String projectPath = project.getPath();
    String projectName = project.getName();
    Provider<String> profileProperty = project.getProviders().gradleProperty(Profile.PROPERTY);
    project
        .getTasks()
        .register(
            INFO,
            SterlingInfoTask.class,
            task -> {
              task.setGroup(GROUP);
              task.setDescription("Prints Sterling's resolved configuration.");
              task.getJson().convention(false);
              task.getProjectPath().set(projectPath);
              task.getProjectName().set(projectName);
              task.getProfileProperty().set(profileProperty);
              task.getToolVersions().set(ToolVersions.all());
              task.getVersionOverrides().convention(Map.of());
              task.getProfile().set(sterling.getProfile());
              task.getAttachToCheck().set(sterling.getAttachToCheck());
              task.getJavaToolchain().convention(JAVA_NOT_APPLIED);
              task.getFormatEnabled().set(sterling.getFormat().getEnabled());
              task.getFormatStyle().set(sterling.getFormat().getStyle());
              task.getFormatAnnotations().set(sterling.getFormat().getFormatAnnotations());
              task.getFormatRatchetFrom()
                  .set(
                      Validation.notEmpty(
                          sterling.getFormat().getRatchetFrom(), "format.ratchetFrom"));
              task.getErrorProneEnabled().set(sterling.getErrorProne().getEnabled());
              task.getWarningsAsErrors().set(sterling.getErrorProne().getWarningsAsErrors());
              task.getWerrorTasks().convention(List.of());
              task.getErrorsAsWarnings().set(sterling.getErrorProne().getErrorsAsWarnings());
              task.getErrorProneNewCodeFrom().set(NewCode.lintFrom(sterling));
              task.getChecks().set(sterling.getErrorProne().getChecks());
              task.getPatchChecks().set(sterling.getErrorProne().getPatchChecks());
              task.getNullAwayEnabled().set(sterling.getNullAway().getEnabled());
              task.getJspecifyMode().set(sterling.getNullAway().getJspecifyMode());
              task.getRequireExplicitNullMarking()
                  .set(sterling.getNullAway().getRequireExplicitNullMarking());
              task.getSpotbugsEnabled().set(sterling.getSpotbugs().getEnabled());
              task.getSpotbugsEffort().set(sterling.getSpotbugs().getEffort());
              task.getSpotbugsReportLevel().set(sterling.getSpotbugs().getReportLevel());
              task.getSpotbugsNewCodeFrom()
                  .set(
                      Validation.notEmpty(
                          sterling.getSpotbugs().getNewCodeFrom(), "spotbugs.newCodeFrom"));
              task.getExcludeFilter()
                  .set(
                      sterling
                          .getSpotbugs()
                          .getExcludeFilter()
                          .map(file -> relativePath(projectDir, file.getAsFile())));
              task.getBaselineFile()
                  .set(
                      sterling
                          .getSpotbugs()
                          .getBaselineFile()
                          .map(file -> relativePath(projectDir, file.getAsFile())));
              task.getCoverageEnabled().set(sterling.getCoverage().getEnabled());
              var coverage = sterling.getCoverage();
              task.getInstruction()
                  .set(Validation.percent(coverage.getInstruction(), "coverage.instruction"));
              task.getBranch().set(Validation.percent(coverage.getBranch(), "coverage.branch"));
              task.getCoverageExcludes().set(coverage.getExcludes());
              task.getNewCodeFrom()
                  .set(Validation.notEmpty(coverage.getNewCodeFrom(), "coverage.newCodeFrom"));
              task.getInstructionFloor()
                  .set(
                      Validation.percent(
                          coverage.getInstructionFloor(), "coverage.instructionFloor"));
              task.getCoverageTestTasks().convention(List.of());
              task.getTestedBy().convention(List.of());
              task.getPackagesCounted().convention(false);
              task.getExcludesMainClass().convention(false);
              task.getUnsupportedPlugins().convention(List.of());
            });
  }

  // Not a lambda or a record, so the configuration cache can store and load it.
  private static final class NotGenerated implements Spec<File> {
    private final Provider<String> pattern;

    NotGenerated(Provider<String> pattern) {
      this.pattern = pattern;
    }

    @Override
    public boolean isSatisfiedBy(File directory) {
      return !GeneratedPaths.isGenerated(directory, pattern.get());
    }
  }

  /**
   * A file's path relative to a directory, with {@code /} separators, as {@code stlInfo} reports
   * it. A file outside the directory keeps a {@code ../} path; one on another drive, which no
   * relative path reaches, is given as an absolute path.
   *
   * @param dir the directory, usually the project directory
   * @param file the file
   * @return the relative path, or the absolute one across drives
   */
  static String relativePath(File dir, File file) {
    Path base = dir.toPath().toAbsolutePath();
    Path target = file.toPath().toAbsolutePath();
    Path path = Objects.equals(base.getRoot(), target.getRoot()) ? base.relativize(target) : target;
    return path.toString().replace(File.separatorChar, '/');
  }

  /**
   * Adds a report file to one of {@code stlInfo}'s report maps.
   *
   * @param project the project
   * @param reports which map, such as {@link SterlingInfoTask#getSpotbugsReports()}
   * @param format the report format, such as {@code xml}
   * @param location the report file
   */
  static void reportToInfo(
      Project project,
      Function<SterlingInfoTask, MapProperty<String, String>> reports,
      String format,
      Provider<RegularFile> location) {
    File projectDir = project.getProjectDir();
    // A plain provider: the location's own carries a dependency on the report task, which
    // stlInfo must not run.
    Provider<String> path =
        project.getProviders().provider(() -> relativePath(projectDir, location.get().getAsFile()));
    project
        .getTasks()
        .named(INFO, SterlingInfoTask.class)
        .configure(task -> reports.apply(task).put(format, path));
  }

  private static void configureJava(Project project, SterlingExtension sterling) {
    var compileJava = project.getTasks().named("compileJava", JavaCompile.class);
    Provider<Integer> toolchainVersion =
        compileJava
            .flatMap(JavaCompile::getJavaCompiler)
            .map(compiler -> compiler.getMetadata().getLanguageVersion().asInt());

    var toolchainCheck =
        project
            .getTasks()
            .register(
                TOOLCHAIN_CHECK,
                ToolchainCheckTask.class,
                task -> {
                  // No group: compileJava runs it, so it's not one to run by hand.
                  task.setDescription("Fails when the Java toolchain is below " + MIN_JAVA + ".");
                  task.getLanguageVersion().set(toolchainVersion);
                  task.getMarker()
                      .set(
                          project
                              .getLayout()
                              .getBuildDirectory()
                              .file("sterling/toolchain-check.txt"));
                });
    compileJava.configure(task -> task.dependsOn(toolchainCheck));

    project
        .getTasks()
        .named(INFO, SterlingInfoTask.class)
        .configure(task -> {
          task.getJavaToolchain().set(toolchainVersion.map(String::valueOf));
          task.getPackagesCounted().set(true);
          task.getMainSourceDirectories()
              .from(
                  project
                      .getExtensions()
                      .getByType(SourceSetContainer.class)
                      .getByName("main")
                      .getJava()
                      .getSourceDirectories()
                      .filter(new NotGenerated(GeneratedPaths.pattern(project))));
          task.getCoverageTestTasks()
              .set(
                  project.provider(
                      () -> Coverage.shownTests(project.getTasks(), sterling.getCoverage())));
          task.getTestedBy().set(project.provider(() -> TestedBy.modules(project)));
        });

    Formatting.configure(project, sterling);
    var generated = GeneratedClasses.register(project);
    Coverage.configure(project, sterling, generated);
    Spotbugs.configure(project, sterling, generated);
    ErrorProne.configure(project, sterling);
    Fix.configure(project, sterling);
    Findings.configure(project, sterling);
    NewCode.formatLast(project, sterling);
    project
        .getTasks()
        .named(INFO, SterlingInfoTask.class)
        .configure(task -> task.getVersionOverrides().set(VersionOverrides.of(project)));
  }
}
