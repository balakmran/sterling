package dev.balakmran.sterling;

import static dev.balakmran.sterling.Flags.whenOn;

import com.diffplug.gradle.spotless.FormatExtension;
import com.diffplug.gradle.spotless.SpotlessCheck;
import com.diffplug.gradle.spotless.SpotlessExtension;
import com.diffplug.gradle.spotless.SpotlessTask;
import com.diffplug.spotless.FormatterStep;
import com.diffplug.spotless.LineEnding;
import dev.balakmran.sterling.internal.GeneratedPaths;
import dev.balakmran.sterling.internal.Troubleshooting;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.logging.Logger;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Configures Spotless with google-java-format for {@code stlFmt} and {@code stlFmtCheck}.
 *
 * <p>Spotless is applied whatever {@code format.enabled} says. While it's off, the Sterling tasks
 * don't depend on Spotless's and its Java format is left as the project configures it, so a project
 * can run another formatter. Spotless has no lazy API for its steps, so {@code format.enabled},
 * {@code format.style}, {@code format.formatAnnotations} and {@code format.ratchetFrom} are read in
 * the {@code spotless { java { } }} action, which Spotless runs in its {@code afterEvaluate} or
 * when {@code spotlessJava} is realised, whichever is later, and are final from then on.
 *
 * <p>Spotless formats the Java files in every source set's directories, taken as plain directories
 * so that no generator that writes into a source set, such as {@code processAot} or protobuf's
 * {@code generateProto}, runs to format or check them. Generated sources, under {@code
 * build/generate*}, are left out, and so are Spring Boot's AOT source sets ({@link SpringAot}).
 */
final class Formatting {
  /** Generated sources, wherever a generator puts them under a build directory. */
  static final String GENERATED_SOURCES = "**/build/generate*/**";

  // Spotless's message when a format gets a second step of the same name.
  private static final String DUPLICATE_STEP = "Multiple steps with name '";

  private static final String SPOTLESS_JAVA = "spotlessJava";

  // Sterling's own step, and the steps that lay out a whole Java file too, by Spotless's names.
  private static final String GOOGLE_JAVA_FORMAT = "google-java-format";
  private static final Map<String, String> OTHER_FORMATTERS =
      Map.of(
          "palantir-java-format", "palantirJavaFormat()",
          "eclipse jdt formatter", "eclipse()",
          "prince-of-space", "princeOfSpace()");

  private Formatting() {}

  /**
   * Applies and configures Spotless, and connects it to the Sterling tasks.
   *
   * @param project a project with the {@code java} plugin applied
   * @param sterling the project's {@code sterling} extension
   */
  static void configure(Project project, SterlingExtension sterling) {
    project.getPluginManager().apply("com.diffplug.spotless");
    SpotlessExtension spotless = project.getExtensions().getByType(SpotlessExtension.class);
    // Sterling owns `check`; only stlCheck attaches to it.
    spotless.setEnforceCheck(false);
    // Spotless's default reads git settings while configuring, which defeats the configuration
    // cache. Formatting is about layout; keep each file's line endings as they are.
    spotless.setLineEndings(LineEnding.PRESERVE);
    // Spotless runs this action in its afterEvaluate, or when spotlessJava is realised if that's
    // later; a set after that must fail rather than be ignored.
    Property<Boolean> enabled = sterling.getFormat().getEnabled();
    enabled.finalizeValueOnRead();
    Property<FormatSettings.Style> style = sterling.getFormat().getStyle();
    style.finalizeValueOnRead();
    Property<Boolean> formatAnnotations = sterling.getFormat().getFormatAnnotations();
    formatAnnotations.finalizeValueOnRead();
    Property<String> ratchet = sterling.getFormat().getRatchetFrom();
    ratchet.finalizeValueOnRead();
    Provider<String> ratchetFrom = Validation.notEmpty(ratchet, "format.ratchetFrom");
    spotless.java(java -> {
      // Off, the Java format is the project's own: its formatter, target and encoding.
      if (!enabled.get()) {
        return;
      }
      try {
        // The google-java-format step also removes unused imports.
        var googleJavaFormat = java.googleJavaFormat(ToolVersions.get("google-java-format"));
        if (style.get() == FormatSettings.Style.AOSP) {
          googleJavaFormat.aosp();
        }
        if (formatAnnotations.get()) {
          java.formatAnnotations();
        }
      } catch (GradleException e) {
        // Fails here only when the project's step came first, as from a convention plugin.
        if (e.getMessage() != null && e.getMessage().startsWith(DUPLICATE_STEP)) {
          throw new GradleException(duplicateStepMessage(formatAnnotations.get()), e);
        }
        throw e;
      }
      useCompileEncoding(project, java);
      Provider<String> generated = GeneratedPaths.pattern(project);
      // Plain directories: Spotless's default target runs every generator that writes a source set.
      var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
      var plugins = project.getPluginManager();
      java.target(
          project
              .files(
                  (Callable<?>)
                      () ->
                          SpringAot.javaSourceDirectories(
                              sourceSets, SpringAot.applied(plugins), generated.get()))
              .getAsFileTree()
              .matching(files -> files.include("**/*.java").exclude(new Generated(generated))));
      // Again by name, for a target the project sets itself.
      java.targetExclude(GENERATED_SOURCES);
      // On this format only, so the project's other Spotless formats keep their own ratchet.
      if (ratchetFrom.isPresent()) {
        java.ratchetFrom(ratchetFrom.get());
      }
    });

    warnAboutSecondFormatter(project, enabled);
    // A convention, so a project's own message wins; stlFmt fixes the files only while it's on.
    project
        .getTasks()
        .withType(SpotlessCheck.class)
        .configureEach(task -> {
          String spotlessFix = task.getRunToFixMessage().getOrNull();
          if (spotlessFix != null) {
            String sterlingFix = spotlessFix.replace("spotlessApply", SterlingPlugin.FMT);
            task.getRunToFixMessage().convention(enabled.map(on -> on ? sterlingFix : spotlessFix));
          }
        });
    project
        .getTasks()
        .named(SterlingPlugin.FMT)
        .configure(task ->
            task.dependsOn(
                whenOn(
                    project.getProviders(), enabled, project.getTasks().named("spotlessApply"))));
    project
        .getTasks()
        .named(SterlingPlugin.FMT_CHECK)
        .configure(task ->
            task.dependsOn(
                whenOn(
                    project.getProviders(), enabled, project.getTasks().named("spotlessCheck"))));
  }

  // Generated files in a directory that isn't all generated, such as the build directory itself.
  // Not a lambda or a record: Gradle 9.0 can't load a record from the configuration cache.
  private static final class Generated implements Spec<FileTreeElement> {
    private final Provider<String> pattern;

    Generated(Provider<String> pattern) {
      this.pattern = pattern;
    }

    @Override
    public boolean isSatisfiedBy(FileTreeElement element) {
      return element.getFile().getPath().matches(pattern.get());
    }
  }

  /**
   * Has Spotless read and write Java sources in {@code compileJava}'s encoding, when the project
   * sets one, instead of Spotless's UTF-8.
   *
   * <p>An encoding the project gave Spotless wins: one other than UTF-8 is left alone here, and a
   * {@code spotless { java { } }} block after Sterling's runs later.
   *
   * @param project a project with the {@code java} plugin applied
   * @param java Spotless's Java format
   */
  private static void useCompileEncoding(Project project, FormatExtension java) {
    String encoding =
        project
            .getTasks()
            .named(JavaPlugin.COMPILE_JAVA_TASK_NAME, JavaCompile.class)
            .get()
            .getOptions()
            .getEncoding();
    // javac reports an encoding it doesn't know; formatting needn't fail the configuration first.
    if (encoding != null
        && StandardCharsets.UTF_8.equals(java.getEncoding())
        && isCharset(encoding)) {
      java.setEncoding(encoding);
    }
  }

  private static boolean isCharset(String name) {
    try {
      return Charset.isSupported(name);
    } catch (IllegalCharsetNameException e) {
      return false;
    }
  }

  /**
   * Warns when the project's own {@code spotless { java { } }} block adds another Java formatter:
   * both run, and the last one decides the layout.
   *
   * <p>It's a warning because such a build works, only not in the layout one of the two promises.
   * The steps are complete once the task graph is, and a build that doesn't format isn't warned,
   * nor is one that took Sterling's step out with {@code clearSteps()}. A configuration cache hit
   * doesn't repeat the warning.
   *
   * @param project a project with Spotless's Java format configured
   * @param enabled whether Sterling's formatting is on
   */
  private static void warnAboutSecondFormatter(Project project, Provider<Boolean> enabled) {
    // Taken out here: the listener must not hold on to the project.
    var spotlessJava = project.getTasks().named(SPOTLESS_JAVA, SpotlessTask.class);
    String path = project.absoluteProjectPath(SPOTLESS_JAVA);
    String name = project.getDisplayName();
    Logger logger = project.getLogger();
    project
        .getGradle()
        .getTaskGraph()
        .whenReady(graph -> {
          if (!enabled.get() || !graph.hasTask(path)) {
            return;
          }
          List<String> steps = stepNames(spotlessJava.get());
          int sterlings = steps.indexOf(GOOGLE_JAVA_FORMAT);
          if (sterlings < 0) {
            return;
          }
          for (int i = 0; i < steps.size(); i++) {
            String other = OTHER_FORMATTERS.get(steps.get(i));
            if (other != null) {
              logger.warn("Warning: " + secondFormatterMessage(name, other, i > sterlings));
            }
          }
        });
  }

  // Spotless gives a task's steps only through an internal method. The build may load a newer
  // Spotless without it, and a warning isn't worth failing for.
  private static List<String> stepNames(SpotlessTask task) {
    try {
      return task.getStepsInternalRoundtrip().getSteps().stream()
          .map(FormatterStep::getName)
          .toList();
    } catch (LinkageError e) {
      return List.of();
    }
  }

  /**
   * What a second Java formatter in Spotless does, and what to do about it.
   *
   * @param project the project's display name, such as {@code project ':api'}
   * @param formatter the Spotless method that adds the other formatter
   * @param runsLast whether it runs after google-java-format
   * @return the message
   */
  static String secondFormatterMessage(String project, String formatter, boolean runsLast) {
    String effect =
        runsLast
            ? " after Sterling's google-java-format in "
                + project
                + ", so stlFmt and stlFmtCheck follow "
                + formatter
                + "."
            : " before Sterling's google-java-format in " + project + ", which overwrites it.";
    return Troubleshooting.SECOND_FORMATTER.after(
        "Spotless runs "
            + formatter
            + effect
            + " Remove "
            + formatter
            + " from the project's spotless { java { } } block.");
  }

  /**
   * Why a project can't add Sterling's Spotless steps as well as Sterling, and what to do.
   *
   * @param formatAnnotations whether {@code format.formatAnnotations} adds that step too
   * @return the message, naming the version Sterling pins
   */
  static String duplicateStepMessage(boolean formatAnnotations) {
    String steps = "google-java-format " + ToolVersions.get("google-java-format");
    return Troubleshooting.SPOTLESS_STEP.after(
        formatAnnotations
            ? "Sterling adds "
                + steps
                + " and formatAnnotations() to Spotless itself. Remove both from the project's"
                + " spotless { java { } } block; its other steps keep working."
            : "Sterling adds "
                + steps
                + " to Spotless itself. Remove googleJavaFormat() from the project's"
                + " spotless { java { } } block; its other steps keep working.");
  }
}
