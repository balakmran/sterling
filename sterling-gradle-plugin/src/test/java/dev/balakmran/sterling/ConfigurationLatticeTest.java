package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.internal.DemotedErrors;
import dev.balakmran.sterling.internal.ErrorsAsWarnings;
import dev.balakmran.sterling.internal.SterlingInfoTask;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.ltgt.gradle.errorprone.ErrorProneOptions;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The plugin's wiring across the settings a project can combine: for each of a few dozen projects
 * built on the real plugin, every setting is left at its profile's default, switched on, or
 * switched off, and the tasks, dependencies and {@code stlInfo} model must follow it.
 *
 * <p>The projects are a pairwise covering array: every pair of values of any two settings meets in
 * at least one of them, which is where flags that interact show up, in a tenth of the projects all
 * their combinations would take. A few more cover the corners the array can't, such as a project
 * without the {@code java} plugin.
 */
class ConfigurationLatticeTest {
  private enum Level {
    DEFAULT,
    ON,
    OFF;

    boolean resolve(boolean profileDefault) {
      return this == DEFAULT ? profileDefault : this == ON;
    }
  }

  /** One project's settings; each {@link Level} is applied to the setting of its name. */
  private record Settings(
      Profile profile,
      Level attachToCheck,
      Level format,
      Level errorProne,
      Level nullAway,
      Level spotbugs,
      Level coverage,
      Level warningsAsErrors,
      Level errorsAsWarnings,
      Level newCodeFrom) {
    boolean attach() {
      return attachToCheck.resolve(profile.attachToCheck);
    }

    boolean formatOn() {
      return format.resolve(true);
    }

    boolean errorProneOn() {
      return errorProne.resolve(true);
    }

    boolean nullAwayOn() {
      return nullAway.resolve(true);
    }

    boolean spotbugsOn() {
      return spotbugs.resolve(profile.spotbugs);
    }

    boolean coverageOn() {
      return coverage.resolve(profile.coverage);
    }

    boolean werror() {
      return warningsAsErrors.resolve(profile.warningsAsErrors);
    }

    boolean ewarn() {
      return errorsAsWarnings.resolve(profile.errorsAsWarnings);
    }

    // Unset unless it's on: no profile sets a reference.
    boolean newCode() {
      return newCodeFrom == Level.ON;
    }

    @Override
    public String toString() {
      return "%s attach=%s format=%s errorProne=%s nullAway=%s spotbugs=%s coverage=%s werror=%s ewarn=%s newCode=%s"
          .formatted(
              profile,
              attachToCheck,
              format,
              errorProne,
              nullAway,
              spotbugs,
              coverage,
              warningsAsErrors,
              errorsAsWarnings,
              newCodeFrom);
    }
  }

  private static final List<Profile> PROFILES =
      List.of(Profile.LENIENT, Profile.STANDARD, Profile.STRICT);
  private static final int SETTINGS = 10;
  private static final int VALUES = 3;

  /** A project built from {@link Settings}, with the plugin applied to it. */
  private record Built(Project project, SterlingExtension sterling) {
    Task task(String name) {
      return project.getTasks().getByName(name);
    }
  }

  private static final List<int[]> TABLE = pairwise(SETTINGS, VALUES);

  static Stream<Settings> lattice() {
    return TABLE.stream().map(ConfigurationLatticeTest::settings);
  }

  /**
   * A covering array of strength two: rows of value indexes, so that any two columns hold every
   * pair of values in some row. Rows are picked greedily, the first of those that cover the most
   * new pairs, so the table is the same on every run.
   */
  static List<int[]> pairwise(int columns, int values) {
    Set<List<Integer>> uncovered = new HashSet<>();
    for (int a = 0; a < columns; a++) {
      for (int b = a + 1; b < columns; b++) {
        for (int x = 0; x < values; x++) {
          for (int y = 0; y < values; y++) {
            uncovered.add(List.of(a, x, b, y));
          }
        }
      }
    }
    List<int[]> rows = new ArrayList<>();
    int combinations = (int) Math.pow(values, columns);
    while (!uncovered.isEmpty()) {
      int[] best = null;
      int bestGain = 0;
      for (int code = 0; code < combinations; code++) {
        int[] row = decode(code, columns, values);
        int gain = 0;
        for (int a = 0; a < columns; a++) {
          for (int b = a + 1; b < columns; b++) {
            if (uncovered.contains(List.of(a, row[a], b, row[b]))) {
              gain++;
            }
          }
        }
        if (gain > bestGain) {
          best = row;
          bestGain = gain;
        }
      }
      if (best == null) {
        throw new AssertionError("No row covers a pair that is still uncovered");
      }
      for (int a = 0; a < columns; a++) {
        for (int b = a + 1; b < columns; b++) {
          uncovered.remove(List.of(a, best[a], b, best[b]));
        }
      }
      rows.add(best);
    }
    return rows;
  }

  private static int[] decode(int code, int columns, int values) {
    int[] row = new int[columns];
    for (int i = 0; i < columns; i++) {
      row[i] = code % values;
      code /= values;
    }
    return row;
  }

  private static Settings settings(int[] row) {
    Level[] levels = Level.values();
    return new Settings(
        PROFILES.get(row[0]),
        levels[row[1]],
        levels[row[2]],
        levels[row[3]],
        levels[row[4]],
        levels[row[5]],
        levels[row[6]],
        levels[row[7]],
        levels[row[8]],
        levels[row[9]]);
  }

  private static Built build(Settings settings, boolean java) {
    Project project = ProjectBuilder.builder().build();
    if (java) {
      project.getPluginManager().apply("java");
    }
    project.getPluginManager().apply(SterlingPlugin.class);
    SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
    sterling.getProfile().set(settings.profile());
    set(sterling.getAttachToCheck(), settings.attachToCheck());
    set(sterling.getFormat().getEnabled(), settings.format());
    set(sterling.getErrorProne().getEnabled(), settings.errorProne());
    set(sterling.getNullAway().getEnabled(), settings.nullAway());
    set(sterling.getSpotbugs().getEnabled(), settings.spotbugs());
    set(sterling.getCoverage().getEnabled(), settings.coverage());
    set(sterling.getErrorProne().getWarningsAsErrors(), settings.warningsAsErrors());
    set(sterling.getErrorProne().getErrorsAsWarnings(), settings.errorsAsWarnings());
    if (settings.newCode()) {
      sterling.getErrorProne().getNewCodeFrom().set("main");
      sterling.getSpotbugs().getNewCodeFrom().set("main");
    }
    return new Built(project, sterling);
  }

  private static void set(Property<Boolean> property, Level level) {
    if (level != Level.DEFAULT) {
      property.set(level == Level.ON);
    }
  }

  // What a task depends on directly, and everything it reaches by dependsOn alone.
  private static Set<String> dependencies(Task task) {
    return task.getTaskDependencies().getDependencies(task).stream()
        .map(Task::getName)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  // Follows the lifecycle tasks Sterling registers and stops at the tool tasks it wires them to:
  // walking a tool's own task inputs asks for values a project that doesn't run it never sets.
  private static Set<String> reachable(Task from) {
    Set<String> seen = new LinkedHashSet<>();
    List<Task> queue = new ArrayList<>(List.of(from));
    while (!queue.isEmpty()) {
      Task task = queue.remove(queue.size() - 1);
      for (Task next : task.getTaskDependencies().getDependencies(task)) {
        if (seen.add(next.getName())
            && next.getName().matches("stl(Fmt|Lint|Bugs|Cov)Check|stl(Lint|Bugs|Cov)")) {
          queue.add(next);
        }
      }
    }
    return seen;
  }

  private static Set<String> modules(Project project, String configuration) {
    // The same dependencies the configuration would resolve, without resolving any.
    return project
        .getConfigurations()
        .getByName(configuration)
        .getIncoming()
        .getDependencies()
        .stream()
        .map((Dependency d) -> d.getGroup() + ":" + d.getName())
        .collect(Collectors.toSet());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lattice")
  void errorsAsWarningsWithWarningsAsErrorsFailsExactlyWhileErrorProneIsOn(Settings settings) {
    Built built = build(settings, true);
    var compile = (JavaCompile) built.task("compileJava");
    CommandLineArgumentProvider provider =
        compile.getOptions().getCompilerArgumentProviders().stream()
            .filter(ErrorsAsWarnings.class::isInstance)
            .findFirst()
            .orElseThrow();

    if (settings.ewarn() && settings.werror() && settings.errorProneOn()) {
      assertThatThrownBy(provider::asArguments).isInstanceOf(InvalidUserDataException.class);
    } else {
      assertThatCode(provider::asArguments).doesNotThrowAnyException();
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lattice")
  void aToolThatIsOffAddsNoDependencyAndItsTasksAreNotRun(Settings settings) {
    Built built = build(settings, true);
    boolean nullAwayActive = settings.errorProneOn() && settings.nullAwayOn();

    assertThat(
            modules(built.project(), "errorprone")
                .contains("com.google.errorprone:error_prone_core"))
        .describedAs("Error Prone's jar")
        .isEqualTo(settings.errorProneOn());
    assertThat(modules(built.project(), "errorprone").contains("com.uber.nullaway:nullaway"))
        .describedAs("NullAway's jar")
        .isEqualTo(nullAwayActive);
    for (String compileOnly : List.of("compileOnly", "testCompileOnly")) {
      assertThat(modules(built.project(), compileOnly).contains("org.jspecify:jspecify"))
          .describedAs("JSpecify on %s", compileOnly)
          .isEqualTo(nullAwayActive);
    }
    assertThat(dependencies(built.task("stlFmt")).contains("spotlessApply"))
        .describedAs("stlFmt runs Spotless")
        .isEqualTo(settings.formatOn());
    assertThat(dependencies(built.task("stlFmtCheck")).contains("spotlessCheck"))
        .describedAs("stlFmtCheck runs Spotless")
        .isEqualTo(settings.formatOn());
    assertThat(dependencies(built.task("stlLint")).contains("compileJava"))
        .describedAs("stlLint compiles")
        .isEqualTo(settings.errorProneOn());
    assertThat(dependencies(built.task("stlBugs")).contains("spotbugsMain"))
        .describedAs("stlBugs runs SpotBugs")
        .isEqualTo(settings.spotbugsOn());
    assertThat(dependencies(built.task("stlCov")).contains("jacocoTestCoverageVerification"))
        .describedAs("stlCov verifies coverage")
        .isEqualTo(settings.coverageOn());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lattice")
  void newCodeIsGatedByATaskOfItsOwnOnlyWhileTheToolIsOn(Settings settings) {
    Built built = build(settings, true);
    boolean lint = settings.newCode() && settings.errorProneOn();
    boolean bugs = settings.newCode() && settings.spotbugsOn();

    assertThat(dependencies(built.task("stlLint")).contains("stlLintNewCode")).isEqualTo(lint);
    assertThat(dependencies(built.task("stlBugs")).contains("stlBugsNewCode")).isEqualTo(bugs);
    // spotbugsMain's findings are printed once: by the gate, or by the summary.
    Task spotbugsMain = built.task("spotbugsMain");
    assertThat(
            spotbugsMain.getFinalizedBy().getDependencies(spotbugsMain).stream()
                .anyMatch(task -> task.getName().equals("stlBugsSummary")))
        .isEqualTo(settings.spotbugsOn() && !bugs);
    var compile = (JavaCompile) built.task("compileJava");
    var errorProne =
        ((ExtensionAware) compile.getOptions()).getExtensions().getByType(ErrorProneOptions.class);
    // Its own option keeps the setting's value; the errors are demoted after it.
    assertThat(errorProne.getAllErrorsAsWarnings().get()).isEqualTo(settings.ewarn());
    assertThat(errorProne.getErrorproneArgumentProviders())
        .hasOnlyElementsOfType(DemotedErrors.class)
        .hasSize(1)
        .allSatisfy(
            demoted -> assertThat(demoted.asArguments().iterator().hasNext()).isEqualTo(lint));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lattice")
  void nullAwayNeverRunsWithoutErrorProne(Settings settings) {
    Built built = build(settings, true);

    boolean active = NullAway.active(built.sterling()).get();

    assertThat(active).isEqualTo(settings.errorProneOn() && settings.nullAwayOn());
    if (!settings.errorProneOn()) {
      assertThat(active).isFalse();
    }
    var model = built.task("stlInfo");
    @SuppressWarnings("unchecked")
    var nullAway = (Map<String, Object>) ((SterlingInfoTask) model).jsonModel("21").get("nullAway");
    assertThat(nullAway).containsEntry("active", active);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lattice")
  void stlCheckAlwaysReachesEveryEnabledToolAndTheFindings(Settings settings) {
    Built built = build(settings, true);
    Task check = built.task("stlCheck");

    assertThat(dependencies(check)).contains("stlFmtCheck", "stlLint", "stlBugs", "stlCov", "test");
    for (String name : List.of("stlLint", "stlBugs", "stlCov")) {
      assertThat(finalizers(built.task(name))).contains("stlFindings");
    }
    // It waits for the format check, and formatting in the same build waits for stlFindings.
    assertThat(finalizers(check)).doesNotContain("stlFindings");
    Set<String> reached = reachable(check);
    // The lifecycle tasks are the same whatever the flags say; each flag decides what they run.
    assertThat(reached.contains("spotlessCheck")).isEqualTo(settings.formatOn());
    assertThat(reached.contains("spotbugsMain")).isEqualTo(settings.spotbugsOn());
    assertThat(reached.contains("jacocoTestCoverageVerification")).isEqualTo(settings.coverageOn());
    if (settings.errorProneOn()) {
      assertThat(reached).contains("compileJava", "compileTestJava");
    }
    assertThat(dependencies(built.task("check")).contains("stlCheck")).isEqualTo(settings.attach());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lattice")
  void stlInfoReportsTheSettingsTheProjectResolvesTo(Settings settings) {
    Built built = build(settings, true);

    Map<String, Object> model = ((SterlingInfoTask) built.task("stlInfo")).jsonModel("21");

    assertThat(model).containsEntry("profile", settings.profile().name());
    assertThat(model).containsEntry("attachToCheck", settings.attach());
    assertThat(section(model, "format")).containsEntry("enabled", settings.formatOn());
    assertThat(section(model, "errorProne"))
        .containsEntry("enabled", settings.errorProneOn())
        .containsEntry("warningsAsErrors", settings.werror())
        .containsEntry("errorsAsWarnings", settings.ewarn())
        .containsEntry("newCodeFrom", settings.newCode() ? "main" : null);
    assertThat(section(model, "nullAway")).containsEntry("enabled", settings.nullAwayOn());
    assertThat(section(model, "spotbugs")).containsEntry("enabled", settings.spotbugsOn());
    assertThat(section(model, "coverage")).containsEntry("enabled", settings.coverageOn());
    JsonSchemas.assertValid(
        "stl-info.v1.schema.json", ((SterlingInfoTask) built.task("stlInfo")).renderJson("21"));
  }

  private static Set<String> finalizers(Task task) {
    return task.getFinalizedBy().getDependencies(task).stream()
        .map(Task::getName)
        .collect(Collectors.toSet());
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> section(Map<String, Object> model, String name) {
    return (Map<String, Object>) Objects.requireNonNull(model.get(name));
  }

  @Test
  void everyPairOfValuesOfAnyTwoSettingsMeetsInSomeProject() {
    List<int[]> rows = TABLE;

    for (int a = 0; a < SETTINGS; a++) {
      for (int b = a + 1; b < SETTINGS; b++) {
        for (int x = 0; x < VALUES; x++) {
          for (int y = 0; y < VALUES; y++) {
            int first = a;
            int second = b;
            int left = x;
            int right = y;
            assertThat(rows)
                .describedAs("settings %d=%d and %d=%d", a, x, b, y)
                .anyMatch(row -> row[first] == left && row[second] == right);
          }
        }
      }
    }
    assertThat(rows).hasSizeLessThan(40);
  }

  @Test
  void withoutTheJavaPluginNothingIsAddedAndNothingFails() {
    for (Profile profile : PROFILES) {
      Settings settings =
          new Settings(
              profile,
              Level.DEFAULT,
              Level.ON,
              Level.ON,
              Level.ON,
              Level.ON,
              Level.ON,
              Level.ON,
              Level.ON,
              Level.ON);
      Built built = build(settings, false);

      assertThat(reachable(built.task("stlCheck")))
          .describedAs("%s without java", profile)
          .containsExactlyInAnyOrder("stlFmtCheck", "stlLint", "stlBugs", "stlCov");
      for (String tool :
          List.of(
              "spotlessCheck", "spotbugsMain", "jacocoTestCoverageVerification", "compileJava")) {
        assertThat(built.project().getTasks().getNames()).doesNotContain(tool);
      }
      assertThat(dependencies(built.task("check")).contains("stlCheck"))
          .isEqualTo(profile.attachToCheck);
      var model = ((SterlingInfoTask) built.task("stlInfo")).jsonModel("21");
      assertThat(section(model, "javaToolchain")).containsEntry("active", false);
    }
  }

  @Test
  void attachToCheckOnItsOwnDecidesWhetherCheckRunsTheGate() {
    for (Profile profile : PROFILES) {
      for (Level level : List.of(Level.ON, Level.OFF)) {
        Settings settings =
            new Settings(
                profile,
                level,
                Level.DEFAULT,
                Level.DEFAULT,
                Level.DEFAULT,
                Level.DEFAULT,
                Level.DEFAULT,
                Level.DEFAULT,
                Level.DEFAULT,
                Level.DEFAULT);
        Built built = build(settings, true);

        assertThat(dependencies(built.task("check")).contains("stlCheck"))
            .describedAs("%s attachToCheck=%s", profile, level)
            .isEqualTo(level == Level.ON);
        // The gate is the same either way: only whether `check` reaches it differs.
        assertThat(dependencies(built.task("stlCheck")))
            .contains("stlFmtCheck", "stlLint", "stlBugs", "stlCov");
      }
    }
  }

  @Test
  void errorsAsWarningsBesideWarningsAsErrorsIsRefusedOnlyWhileErrorProneRuns() {
    for (boolean errorProne : List.of(true, false)) {
      Settings settings =
          new Settings(
              Profile.STANDARD,
              Level.DEFAULT,
              Level.DEFAULT,
              errorProne ? Level.ON : Level.OFF,
              Level.DEFAULT,
              Level.DEFAULT,
              Level.DEFAULT,
              Level.ON,
              Level.ON,
              Level.DEFAULT);
      Built built = build(settings, true);
      var compile = (JavaCompile) built.task("compileJava");
      var arguments =
          compile.getOptions().getCompilerArgumentProviders().stream()
              .filter(ErrorsAsWarnings.class::isInstance)
              .findFirst()
              .orElseThrow();

      if (errorProne) {
        assertThatThrownBy(arguments::asArguments)
            .isInstanceOf(InvalidUserDataException.class)
            .hasMessageContaining("errorsAsWarnings")
            .hasMessageContaining("warningsAsErrors");
      } else {
        assertThatCode(arguments::asArguments).doesNotThrowAnyException();
      }
    }
  }

  @Test
  void theTableHasNoRepeatedProject() {
    List<String> rows = lattice().map(Settings::toString).toList();

    assertThat(rows).doesNotHaveDuplicates();
  }
}
