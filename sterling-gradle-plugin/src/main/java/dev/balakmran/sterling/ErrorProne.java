package dev.balakmran.sterling;

import dev.balakmran.sterling.ErrorProneSettings.Severity;
import dev.balakmran.sterling.internal.CompileSeverity;
import dev.balakmran.sterling.internal.DemotedErrors;
import dev.balakmran.sterling.internal.ErrorsAsWarnings;
import dev.balakmran.sterling.internal.GeneratedPaths;
import dev.balakmran.sterling.internal.WarningsAsErrors;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.ltgt.gradle.errorprone.CheckSeverity;
import net.ltgt.gradle.errorprone.ErrorProneOptions;
import org.gradle.api.Project;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Configures Error Prone on every {@code JavaCompile} task, and {@code stlLint} to run the
 * compilation of every source set, except Spring Boot's AOT ones ({@link SpringAot}).
 *
 * <p>Sterling applies {@code net.ltgt.errorprone}, which runs Error Prone inside javac and adds the
 * javac flags it needs. {@code errorProne.enabled} turns it on or off per compilation and decides
 * whether {@code error_prone_core} is downloaded at all. NullAway, an Error Prone check, is set up
 * here too ({@link NullAway}). Code under {@code build/generate*} is skipped, whichever generator
 * wrote it. With {@code java-gradle-plugin} applied, the checks that reject Gradle's service
 * injection are off ({@link #GRADLE_INJECTION}).
 */
final class ErrorProne {
  /**
   * A check that only suggests text blocks, and throws on the string literals in the null checks
   * Lombok generates for {@code @NonNull}, failing the compilation (google/error-prone#4918).
   */
  static final String LOMBOK_CRASH = "StringConcatToTextBlock";

  /**
   * Checks that reject how Gradle injects services, into abstract {@code @Inject} getters and
   * through {@code @Inject} constructors of abstract classes. They're off when the {@code
   * java-gradle-plugin} plugin is applied.
   */
  static final Map<String, CheckSeverity> GRADLE_INJECTION =
      // Sorted: the order reaches javac's arguments, so it must not vary between JVMs.
      Collections.unmodifiableMap(
          new TreeMap<>(
              Map.of(
                  "JavaxInjectOnAbstractMethod", CheckSeverity.OFF,
                  "InjectOnConstructorOfAbstractClass", CheckSeverity.OFF)));

  private static final String GRADLE_PLUGIN = "java-gradle-plugin";

  /** The checks {@code stlFix} patches unless {@code errorProne.patchChecks} says otherwise. */
  static final List<String> DEFAULT_PATCH_CHECKS =
      List.of(
          "AnnotationPosition",
          "EmptyBlockTag",
          "MissingOverride",
          "OperatorPrecedence",
          "PatternMatchingInstanceof",
          "UnnecessaryParentheses");

  private static final Set<String> NULL_AWAY_CHECKS =
      Set.of(NullAway.CHECK, NullAway.REQUIRE_EXPLICIT_NULL_MARKING);

  private ErrorProne() {}

  /**
   * Applies and configures Error Prone, and connects compilation to {@code stlLint}.
   *
   * @param project a project with the {@code java} plugin applied
   * @param sterling the project's {@code sterling} extension
   */
  static void configure(Project project, SterlingExtension sterling) {
    project.getPluginManager().apply("net.ltgt.errorprone");
    ErrorProneSettings settings = sterling.getErrorProne();
    Provider<Boolean> enabled = settings.getEnabled();

    // Before Error Prone's own jars: javac starts the first plugin of that name on the path.
    ErrorProneLoader.configure(project, enabled);
    ToolDependencies.addWhenOn(
        project,
        "errorprone",
        "com.google.errorprone",
        "error_prone_core",
        ToolVersions.get("errorprone"),
        enabled);
    Provider<Boolean> nullAway = NullAway.active(sterling);
    NullAway.addDependencies(project, nullAway);

    Provider<Map<String, CheckSeverity>> configured =
        settings
            .getChecks()
            .zip(nullAway, ErrorProne::known)
            .zip(settings.getErrorsAsWarnings(), ErrorProne::severities);
    Provider<Map<String, String>> nullAwayOptions =
        NullAway.checkOptions(nullAway, sterling.getNullAway().getJspecifyMode());
    Provider<Map<String, CheckSeverity>> requireExplicitNullMarking =
        NullAway.requireExplicitNullMarking(
            nullAway,
            sterling.getNullAway().getRequireExplicitNullMarking(),
            settings.getErrorsAsWarnings());
    Provider<Set<String>> newCodeOnly = NewCode.compilations(project, sterling);
    // Set when the plugin is applied, before or after Sterling.
    Property<Boolean> gradlePlugin = project.getObjects().property(Boolean.class).convention(false);
    project.getPluginManager().withPlugin(GRADLE_PLUGIN, plugin -> gradlePlugin.set(true));
    Provider<Map<String, CheckSeverity>> gradleInjection =
        gradlePlugin.map(on -> on ? GRADLE_INJECTION : Map.of());
    Provider<String> generated = GeneratedPaths.pattern(project);
    var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    // Only main: a test or fixtures package rarely has a package-info.java.
    String mainCompile =
        sourceSets.getByName(SourceSet.MAIN_SOURCE_SET_NAME).getCompileJavaTaskName();
    project
        .getTasks()
        .withType(JavaCompile.class)
        .configureEach(compile -> {
          ErrorProneOptions options = options(compile);
          String name = compile.getName();
          Provider<Boolean> judgedLater = newCodeOnly.map(names -> names.contains(name));
          // Conventions, so a project's own options.errorprone settings win.
          options.getEnabled().convention(enabled);
          options.getDisableWarningsInGeneratedCode().convention(true);
          options.getExcludedPaths().convention(generated);
          options.getAllErrorsAsWarnings().convention(settings.getErrorsAsWarnings());
          // First, so a project's own severity for these checks still wins.
          options.getChecks().put(LOMBOK_CRASH, CheckSeverity.OFF);
          options.getChecks().putAll(gradleInjection);
          // NullAway next, so errorProne's own checks can still change its severity.
          options.getChecks().putAll(NullAway.checks(nullAway, settings.getErrorsAsWarnings()));
          if (name.equals(mainCompile)) {
            options.getChecks().putAll(requireExplicitNullMarking);
          }
          options.getChecks().putAll(configured);
          options.getCheckOptions().putAll(nullAwayOptions);
          // Apart from the severities above, so stlLintNewCode can still read them.
          options
              .getErrorproneArgumentProviders()
              .add(
                  new DemotedErrors(
                      judgedLater, project.getProviders().provider(() -> severityFlags(options))));
          compile
              .getOptions()
              .getCompilerArgumentProviders()
              .add(
                  new WarningsAsErrors(
                      settings.getWarningsAsErrors(),
                      judgedLater,
                      Findings.captures(sourceSets, compile)));
          compile
              .getOptions()
              .getCompilerArgumentProviders()
              .add(
                  new ErrorsAsWarnings(
                      settings.getErrorsAsWarnings(),
                      settings.getWarningsAsErrors(),
                      settings.getEnabled()));
        });
    // The Error Prone plugin sets its own convention for each source set's compilation, after the
    // block above for a source set added later; registered last, this one wins.
    sourceSets.configureEach(sourceSet ->
        project
            .getTasks()
            .named(sourceSet.getCompileJavaTaskName(), JavaCompile.class)
            .configure(compile -> options(compile).getEnabled().convention(enabled)));

    var tasks = project.getTasks();
    var plugins = project.getPluginManager();
    // Read when the task graph is built, so source sets and plugins applied later still count.
    Provider<List<TaskProvider<JavaCompile>>> compilations =
        project
            .getProviders()
            .provider(() ->
                enabled.get()
                    ? SpringAot.compilations(sourceSets, tasks, SpringAot.applied(plugins))
                    : List.of());
    tasks.named(SterlingPlugin.LINT).configure(task -> task.dependsOn(compilations));
    NewCode.configureLint(project, sterling);
  }

  private static ErrorProneOptions options(JavaCompile compile) {
    return ((ExtensionAware) compile.getOptions())
        .getExtensions()
        .getByType(ErrorProneOptions.class);
  }

  /**
   * The flags that decide which of a compilation's findings are errors, whoever set them: Sterling,
   * the project through {@code options.errorprone}, or its {@code errorproneArgs}.
   *
   * @param options the compilation's Error Prone options
   * @return the flags, in the order Error Prone gets them
   */
  static List<String> severityFlags(ErrorProneOptions options) {
    List<String> flags = new ArrayList<>();
    if (options.getAllErrorsAsWarnings().getOrElse(false)) {
      flags.add(CompileSeverity.ALL_ERRORS_AS_WARNINGS);
    }
    if (options.getAllDisabledChecksAsWarnings().getOrElse(false)) {
      flags.add(CompileSeverity.ALL_DISABLED_CHECKS_AS_WARNINGS);
    }
    options
        .getChecks()
        .get()
        .forEach((check, severity) ->
            flags.add(
                CompileSeverity.CHECK
                    + check
                    + (severity == CheckSeverity.DEFAULT ? "" : ":" + severity.name())));
    options.getErrorproneArgs().get().stream()
        .filter(argument -> argument.startsWith("-Xep"))
        .forEach(flags::add);
    return List.copyOf(flags);
  }

  /**
   * The severity flags of one of the project's compilations.
   *
   * @param compile the compilation
   * @return its flags, in the order Error Prone gets them
   */
  static List<String> severityFlags(JavaCompile compile) {
    return severityFlags(options(compile));
  }

  /**
   * The checks Error Prone knows of, from those the build sets.
   *
   * <p>{@code NullAway} and {@code RequireExplicitNullMarking} are left out while NullAway isn't
   * running: both live in its jar, which isn't on Error Prone's path then, and Error Prone rejects
   * a check name it doesn't know, even to turn it off.
   *
   * @param checks the severity of each check the build sets
   * @param nullAwayActive whether NullAway runs
   * @return the checks, without NullAway's while it doesn't run
   */
  static Map<String, Severity> known(Map<String, Severity> checks, boolean nullAwayActive) {
    return checks.entrySet().stream()
        .filter(check -> nullAwayActive || !NULL_AWAY_CHECKS.contains(check.getKey()))
        .collect(
            Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> b, TreeMap::new));
  }

  /**
   * Sterling's severities in the form Error Prone's options take.
   *
   * <p>An error is a warning while {@code errorsAsWarnings} is on: Error Prone's own demotion
   * doesn't reach a severity set explicitly.
   *
   * @param checks the severity of each check
   * @param errorsAsWarnings whether errors are reported as warnings
   * @return each check's severity for Error Prone
   */
  static Map<String, CheckSeverity> severities(
      Map<String, Severity> checks, boolean errorsAsWarnings) {
    return checks.entrySet().stream()
        .collect(
            Collectors.toMap(
                Map.Entry::getKey,
                check ->
                    switch (check.getValue()) {
                      case OFF -> CheckSeverity.OFF;
                      case WARN -> CheckSeverity.WARN;
                      case ERROR -> errorsAsWarnings ? CheckSeverity.WARN : CheckSeverity.ERROR;
                    },
                (a, b) -> b,
                TreeMap::new));
  }
}
