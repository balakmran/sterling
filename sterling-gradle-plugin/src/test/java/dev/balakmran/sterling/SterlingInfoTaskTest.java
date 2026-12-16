package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.internal.SterlingInfoTask;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class SterlingInfoTaskTest {
  private static final String SCHEMA = "stl-info.v1.schema.json";

  private final Project project = ProjectBuilder.builder().withName("orders").build();
  private final SterlingExtension sterling;

  SterlingInfoTaskTest() {
    project.getPluginManager().apply(SterlingPlugin.class);
    sterling = project.getExtensions().getByType(SterlingExtension.class);
  }

  private SterlingInfoTask task() {
    return project.getTasks().named(SterlingPlugin.INFO, SterlingInfoTask.class).get();
  }

  private String render() {
    return task().render("25");
  }

  @Test
  void anUnsupportedPluginGetsItsOwnLineAndAJsonEntry() {
    SterlingInfoTask task = task();
    task.getUnsupportedPlugins().add("org.jetbrains.kotlin.jvm");

    assertThat(task.render("25")).contains("\nNot supported:        org.jetbrains.kotlin.jvm");
    assertThat(task.jsonModel("25"))
        .containsEntry("unsupportedPlugins", List.of("org.jetbrains.kotlin.jvm"));
  }

  @Test
  void aToolchainBelow21SaysTheCheckWillFail() {
    SterlingInfoTask task = task();
    task.getJavaToolchain().set("17");

    assertThat(task.render("25"))
        .contains("Java toolchain:       17 (below 21: stlToolchainCheck fails the build)\n");
    assertThat(task.jsonModel("25"))
        .containsEntry("javaToolchain", Map.of("active", true, "version", 17));
  }

  @Test
  void withoutAnUnsupportedPluginThereIsNoLineAndTheJsonListIsEmpty() {
    assertThat(render()).doesNotContain("Not supported");
    assertThat(task().jsonModel("25")).containsEntry("unsupportedPlugins", List.of());
  }

  @Test
  void rendersTheStandardDefaults() {
    String expected =
        String.join(
            "\n",
            "Sterling " + ToolVersions.get("sterling"),
            "Project:              orders",
            "Profile:              STANDARD",
            "Gate wired to check:  yes",
            "Daemon JVM:           25",
            "Java toolchain:       not active (java plugin not applied)",
            "Formatting:           on   (google-java-format "
                + ToolVersions.get("google-java-format")
                + " via Spotless "
                + ToolVersions.get("spotless")
                + ")",
            "Error Prone:          on   ("
                + ToolVersions.get("errorprone")
                + "; warnings are not errors)",
            "NullAway:             on   ("
                + ToolVersions.get("nullaway")
                + "; JSpecify "
                + ToolVersions.get("jspecify")
                + "; @NullMarked code only)",
            "SpotBugs:             on   ("
                + ToolVersions.get("spotbugs")
                + "; effort default; medium confidence and up)",
            "Coverage:             on   (JaCoCo "
                + ToolVersions.get("jacoco")
                + "; instruction >= 80%, branch >= 70%)");

    assertThat(render()).isEqualTo(expected);
  }

  @Test
  void anInstructionFloorWithoutNewCodeFromIsShownAsHavingNoEffect() {
    sterling.getCoverage().getInstructionFloor().set(60);

    assertThat(render())
        .doesNotContain("whole project instruction")
        .contains("branch >= 70%; instructionFloor 60% has no effect without newCodeFrom)");
    assertThat(task().renderJson("25")).contains("\"instructionFloor\":60");

    sterling.getCoverage().getNewCodeFrom().set("main");

    assertThat(render()).contains("; new code since main, whole project instruction >= 60%");
  }

  @Test
  void rendersHowManyChecksAreSetToEachSeverity() {
    sterling.getErrorProne().disable("UnusedVariable");
    sterling.getErrorProne().warn("SystemOut", "DefaultCharset");
    sterling.getErrorProne().error("JavaUtilDate");

    assertThat(render())
        .contains(
            "warnings are not errors; 1 check disabled; 2 checks set to warn;"
                + " 1 check set to error)");
  }

  @Test
  void rendersCountsOffStatesAndTheConsumerFilter() {
    sterling.getErrorProne().disable("UnusedVariable");
    sterling.getSpotbugs().getExcludeFilter().set(project.file("exclude.xml"));
    sterling.getCoverage().getExcludes().addAll(List.of("**/*Application*", "**/generated/**"));
    sterling.getFormat().getEnabled().set(false);

    assertThat(render())
        .contains("Formatting:           off\n")
        .contains("warnings are not errors; 1 check disabled)")
        .contains("; consumer filter merged)")
        .contains("branch >= 70%; 2 excludes)");
  }

  @Test
  void reportsTheSpotbugsBaselineInTextAndJson() {
    assertThat(render()).doesNotContain("baseline");
    assertThat(section(task().jsonModel("25"), "spotbugs").get("baselineFile")).isNull();

    sterling.getSpotbugs().getBaselineFile().set(project.file("config/spotbugs/baseline.xml"));

    assertThat(render()).contains("; baseline config/spotbugs/baseline.xml)");
    assertThat(section(task().jsonModel("25"), "spotbugs").get("baselineFile"))
        .isEqualTo("config/spotbugs/baseline.xml");
  }

  @Test
  void coverageListsTheCountedTestTasks() {
    project
        .getTasks()
        .named(SterlingPlugin.INFO, SterlingInfoTask.class)
        .configure(task -> task.getCoverageTestTasks().set(List.of("test", "integrationTest")));

    assertThat(render()).contains("branch >= 70%; test, integrationTest)");
  }

  @Test
  void coverageListsTheModulesThatTestThisOneUnlessItIsOff() {
    task().getTestedBy().set(List.of(":e2e", ":it"));

    assertThat(render()).contains("branch >= 70%; tested by :e2e, :it)");
    assertThat(section(task().jsonModel("25"), "coverage").get("testedBy"))
        .isEqualTo(List.of(":e2e", ":it"));

    sterling.getCoverage().getEnabled().set(false);

    assertThat(render()).contains("Coverage:             off").doesNotContain("tested by");
  }

  @Test
  void formattingReportsAStyleOtherThanGoogle() {
    sterling.getFormat().getStyle().set(FormatSettings.Style.AOSP);

    assertThat(render())
        .contains(
            "(google-java-format "
                + ToolVersions.get("google-java-format")
                + ", AOSP style via Spotless ");
  }

  @Test
  void formattingReportsTheStyleAndRatchet() {
    sterling.getFormat().getStyle().set(FormatSettings.Style.AOSP);
    sterling.getFormat().getRatchetFrom().set("origin/main");

    assertThat(render())
        .contains(
            ", AOSP style, ratchet from origin/main via Spotless " + ToolVersions.get("spotless"));
  }

  @Test
  void formattingReportsFormatAnnotationsOnlyWhenOn() {
    assertThat(render()).doesNotContain("formatAnnotations");
    assertThat(task().jsonModel("25"))
        .extracting(model -> section(model, "format").get("formatAnnotations"))
        .isEqualTo(false);

    sterling.getFormat().getFormatAnnotations().set(true);

    assertThat(render()).contains(", formatAnnotations on via Spotless ");
  }

  @Test
  void anEmptyRatchetFromFailsWithTheSettingNamed() {
    sterling.getFormat().getRatchetFrom().set("");

    assertThatThrownBy(this::render)
        .rootCause()
        .isInstanceOf(InvalidUserDataException.class)
        .hasMessageContaining("sterling.format.ratchetFrom must not be empty");
  }

  @Test
  void errorProneReportsErrorsAsWarningsOnLenient() {
    assertThat(render()).doesNotContain("errors are warnings");

    sterling.getProfile().set(Profile.LENIENT);

    assertThat(render()).contains("; warnings are not errors; errors are warnings");
    assertThat(section(task().jsonModel("25"), "errorProne").get("errorsAsWarnings"))
        .isEqualTo(true);
  }

  @Test
  void nullAwayReportsJspecifyModeWhenOn() {
    sterling.getProfile().set(Profile.STRICT);

    assertThat(render()).contains("; @NullMarked code only; JSpecify mode)");
  }

  @Test
  void spotbugsReportsTheProfilesEffortAndReportLevel() {
    sterling.getProfile().set(Profile.STRICT);

    assertThat(render()).contains("; effort max; medium confidence and up)");
  }

  @Test
  void nullAwayReportsErrorProneOff() {
    sterling.getErrorProne().getEnabled().set(false);

    assertThat(render()).contains("NullAway:             off (Error Prone off)");
  }

  @Test
  void nullSafetyProgressIsLeftOutWithoutJavaAndWhileNullAwayIsInactive() {
    assertThat(render()).doesNotContain("main packages");
    assertThat(section(task().jsonModel("25"), "nullAway").containsKey("packages")).isFalse();

    SterlingInfoTask task = task();
    task.getPackagesCounted().set(true);
    sterling.getErrorProne().getEnabled().set(false);

    assertThat(task.render("25")).doesNotContain("main packages");
    assertThat(section(task.jsonModel("25"), "nullAway").containsKey("packages")).isFalse();
  }

  @Test
  void nullSafetyProgressCountsMainPackagesAndTheNullMarkedOnes() throws IOException {
    Path source = project.getProjectDir().toPath().resolve("src/main/java");
    Files.createDirectories(source.resolve("app/api"));
    Files.writeString(source.resolve("app/Main.java"), "package app;\nclass Main {}\n");
    Files.writeString(
        source.resolve("app/api/package-info.java"),
        "@org.jspecify.annotations.NullMarked\npackage app.api;\n");
    SterlingInfoTask task = task();
    task.getPackagesCounted().set(true);
    task.getMainSourceDirectories().from(source.toFile());

    assertThat(task.render("25")).contains("; 1 of 2 main packages @NullMarked)");
    assertThat(section(section(task.jsonModel("25"), "nullAway"), "packages"))
        .isEqualTo(
            Map.of("total", 2, "nullMarked", 1, "nullUnmarked", 0, "unmarked", List.of("app")));
  }

  @Test
  void nullUnmarkedPackagesAreCountedAfterTheNullMarkedOnesAndListedInJson() throws IOException {
    Path source = project.getProjectDir().toPath().resolve("src/main/java");
    for (String pkg : List.of("app/api", "app/legacy", "app/other")) {
      Files.createDirectories(source.resolve(pkg));
      Files.writeString(source.resolve(pkg + "/A.java"), "class A {}\n");
    }
    Files.writeString(
        source.resolve("app/api/package-info.java"), "@NullMarked\npackage app.api;\n");
    Files.writeString(
        source.resolve("app/legacy/package-info.java"), "@NullUnmarked\npackage app.legacy;\n");
    SterlingInfoTask task = task();
    task.getPackagesCounted().set(true);
    task.getMainSourceDirectories().from(source.toFile());

    assertThat(task.render("25")).contains("; 1 of 3 main packages @NullMarked, 1 @NullUnmarked)");
    Map<?, ?> packages = section(section(task.jsonModel("25"), "nullAway"), "packages");
    assertThat(packages.get("nullUnmarked")).isEqualTo(1);
    assertThat(packages.get("unmarked")).isEqualTo(List.of("app.other"));
  }

  @Test
  void requireExplicitNullMarkingIsShownInTextAndJsonOnlyWhileOn() {
    assertThat(render()).doesNotContain("explicit null marking");
    assertThat(section(task().jsonModel("25"), "nullAway").get("requireExplicitNullMarking"))
        .isEqualTo(false);

    sterling.getNullAway().getRequireExplicitNullMarking().set(true);

    assertThat(render()).contains("; @NullMarked code only; explicit null marking required)");
    assertThat(section(task().jsonModel("25"), "nullAway").get("requireExplicitNullMarking"))
        .isEqualTo(true);
  }

  @Test
  void requireExplicitNullMarkingIsntShownInTextWhileNullAwayIsOff() {
    sterling.getNullAway().getRequireExplicitNullMarking().set(true);
    sterling.getNullAway().getEnabled().set(false);

    assertThat(render()).contains("NullAway:             off\n").doesNotContain("explicit null");
  }

  @Test
  void requireExplicitNullMarkingComesAfterJspecifyModeAndBeforeThePackageCount()
      throws IOException {
    Path source = project.getProjectDir().toPath().resolve("src/main/java");
    Files.createDirectories(source.resolve("app"));
    Files.writeString(source.resolve("app/Main.java"), "package app;\nclass Main {}\n");
    sterling.getNullAway().getJspecifyMode().set(true);
    sterling.getNullAway().getRequireExplicitNullMarking().set(true);
    SterlingInfoTask task = task();
    task.getPackagesCounted().set(true);
    task.getMainSourceDirectories().from(source.toFile());

    assertThat(task.render("25"))
        .contains(
            "; @NullMarked code only; JSpecify mode; explicit null marking required;"
                + " 0 of 1 main packages @NullMarked)");
  }

  @Test
  void jsonHasEverySchemaVersion1KeyInTheSchemasOrder() {
    SterlingInfoTask task = task();
    task.getJavaToolchain().set("25");
    task.getPackagesCounted().set(true);
    task.getSpotbugsReports().put("xml", "build/reports/spotbugs/main.xml");
    task.getSpotbugsReports().put("sarif", "build/reports/spotbugs/main.sarif");
    task.getCoverageReports().put("xml", "build/reports/jacoco/test/jacocoTestReport.xml");
    task.getProjectDirectory().set(".");
    task.getFindingsFile().set("build/sterling/findings.json");

    List<String> keys = new ArrayList<>();
    collectKeys("", task.jsonModel("25"), keys);

    // Removing or renaming a key, or changing a value's type, must raise the schema version.
    assertThat(SterlingInfoTask.SCHEMA_VERSION).isEqualTo(1);
    // Every key but the inactive toolchain's reason, which an active one leaves out.
    assertThat(keys)
        .containsExactlyElementsOf(
            JsonSchemas.declaredKeys(SCHEMA).stream()
                .filter(key -> !key.equals("javaToolchain.reason"))
                .toList());
    JsonSchemas.assertValid(SCHEMA, task.renderJson("25"));
  }

  @ParameterizedTest
  @EnumSource(Profile.class)
  void jsonMeetsItsSchemaOnEveryProfileWithAndWithoutJava(Profile profile) {
    sterling.getProfile().set(profile);
    JsonSchemas.assertValid(SCHEMA, task().renderJson("21"));

    project.getPluginManager().apply("java");
    JsonSchemas.assertValid(SCHEMA, task().renderJson("21"));
  }

  @Test
  void jsonMeetsItsSchemaWithOverriddenVersionsAndEveryOptionalSetting() {
    SterlingInfoTask task = task();
    task.getVersionOverrides()
        .set(Map.of("errorprone", "9.9.9", "jspecify", SterlingInfoTask.MANAGED));
    sterling.getFormat().getRatchetFrom().set("origin/main");
    sterling.getCoverage().getNewCodeFrom().set("origin/main");
    sterling.getCoverage().getInstructionFloor().set(50);
    sterling.getSpotbugs().getBaselineFile().set(project.file("spotbugs-baseline.xml"));
    sterling.getErrorProne().error("MissingOverride");
    sterling.getErrorProne().warn("UnusedVariable");
    sterling.getErrorProne().disable("StringSplitter");

    JsonSchemas.assertValid(SCHEMA, task.renderJson("25"));
  }

  @Test
  void jsonIsOneLineWithTheResolvedValues() {
    sterling.getErrorProne().disable("UnusedVariable", "MissingSummary");
    sterling.getErrorProne().warn("SystemOut");
    sterling.getErrorProne().error("JavaUtilDate", "DefaultCharset");
    sterling.getCoverage().getInstruction().set(90);

    String json = task().renderJson("25");

    assertThat(json)
        .doesNotContain("\n")
        .startsWith("{\"schemaVersion\":1,\"sterling\":\"" + ToolVersions.get("sterling") + "\"")
        .contains("\"project\":\":\",\"profile\":\"STANDARD\",\"profileProperty\":null")
        .contains("\"daemonJvm\":25")
        .contains(
            "\"disabledChecks\":[\"MissingSummary\",\"UnusedVariable\"],"
                + "\"warnChecks\":[\"SystemOut\"],"
                + "\"errorChecks\":[\"DefaultCharset\",\"JavaUtilDate\"]")
        .contains(
            "\"instruction\":90,\"branch\":70,\"newCodeFrom\":null,\"instructionFloor\":null,"
                + "\"excludes\":[]")
        .contains("\"excludeFilter\":null");
  }

  @Test
  void jsonReportsJavaNotActiveWithoutReports() {
    Map<String, Object> model = task().jsonModel("25");

    assertThat(model.get("javaToolchain"))
        .isEqualTo(Map.of("active", false, "reason", "java plugin not applied"));
    assertThat(section(model, "spotbugs").containsKey("reports")).isFalse();
    assertThat(section(model, "coverage").containsKey("reports")).isFalse();
  }

  @Test
  void jsonReportsNullAwayInactiveWhileErrorProneIsOff() {
    sterling.getErrorProne().getEnabled().set(false);

    Map<?, ?> nullAway = section(task().jsonModel("25"), "nullAway");

    assertThat(nullAway.get("enabled")).isEqualTo(true);
    assertThat(nullAway.get("active")).isEqualTo(false);
  }

  @Test
  void jsonReportsTheFormatStyleAndRatchet() {
    Map<?, ?> defaults = section(task().jsonModel("25"), "format");
    assertThat(defaults.get("style")).isEqualTo("GOOGLE");
    assertThat(defaults.containsKey("ratchetFrom")).isTrue();
    assertThat(defaults.get("ratchetFrom")).isNull();
  }

  @Test
  void jsonReportsASetStyleAndRatchet() {
    sterling.getFormat().getStyle().set(FormatSettings.Style.AOSP);
    sterling.getFormat().getRatchetFrom().set("origin/main");

    Map<?, ?> format = section(task().jsonModel("25"), "format");

    assertThat(format.get("style")).isEqualTo("AOSP");
    assertThat(format.get("ratchetFrom")).isEqualTo("origin/main");
  }

  @Test
  void jsonGivesEachVersionItsSource() {
    SterlingInfoTask task = task();
    task.getVersionOverrides()
        .set(Map.of("errorprone", "9.9.9", "jspecify", SterlingInfoTask.MANAGED));

    Map<String, Object> model = task.jsonModel("25");
    Map<?, ?> errorProne = section(model, "errorProne");
    Map<?, ?> nullAway = section(model, "nullAway");
    Map<?, ?> coverage = section(model, "coverage");

    assertThat(errorProne.get("version")).isEqualTo("9.9.9");
    assertThat(errorProne.get("versionSource")).isEqualTo("project");
    assertThat(nullAway.get("version")).isEqualTo(ToolVersions.get("nullaway"));
    assertThat(nullAway.get("versionSource")).isEqualTo("sterling");
    assertThat(nullAway.containsKey("jspecify")).isTrue();
    assertThat(nullAway.get("jspecify")).isNull();
    assertThat(nullAway.get("jspecifySource")).isEqualTo("project");
    assertThat(coverage.get("versionSource")).isEqualTo("sterling");
  }

  // Dotted key paths in output order: "format.versions.spotless".
  // A nested object of stlInfo's JSON model, which must be there.
  private static Map<?, ?> section(Map<?, ?> model, String key) {
    return (Map<?, ?>) Objects.requireNonNull(model.get(key), key);
  }

  private static void collectKeys(String prefix, Map<?, ?> map, List<String> keys) {
    map.forEach((key, value) -> {
      String path = prefix + key;
      keys.add(path);
      if (value instanceof Map<?, ?> nested) {
        collectKeys(path + ".", nested, keys);
      }
    });
  }
}
