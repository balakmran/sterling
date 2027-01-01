package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import dev.balakmran.sterling.internal.CompileFindings;
import dev.balakmran.sterling.internal.CoverageDataTask;
import dev.balakmran.sterling.internal.CoverageNewCodeTask;
import dev.balakmran.sterling.internal.CoverageSummaryTask;
import dev.balakmran.sterling.internal.ErrorsAsWarnings;
import dev.balakmran.sterling.internal.SpotbugsBaselineTask;
import dev.balakmran.sterling.internal.SterlingInfoTask;
import dev.balakmran.sterling.internal.ToolchainCheckTask;
import dev.balakmran.sterling.internal.Troubleshooting;
import java.beans.Introspector;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.gradle.api.JavaVersion;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The docs must document every setting, and their versions must match what Sterling pins. */
class DocsTest {
  private static final Map<String, String> TOOL_NAMES =
      Map.of(
          "google-java-format", "google-java-format",
          "spotless", "Spotless",
          "errorprone", "Error Prone",
          "nullaway", "NullAway",
          "jspecify", "JSpecify",
          "spotbugs", "SpotBugs",
          "jacoco", "JaCoCo");

  private static final String SITE = "https://balakmran.github.io/sterling/";

  private static final List<String> TOOLS_IN_JSON =
      List.of("format", "errorProne", "nullAway", "spotbugs", "coverage");

  // Each tool's page, and the tools whose pinned versions its summary names.
  private static final Map<String, List<String>> TOOL_PAGES =
      Map.of(
          "formatting.md", List.of("google-java-format", "spotless"),
          "error-prone.md", List.of("errorprone"),
          "nullaway.md", List.of("nullaway", "jspecify"),
          "spotbugs.md", List.of("spotbugs"),
          "coverage.md", List.of("jacoco"));

  private static final List<String> SUMMARY_LABELS =
      List.of("Task", "Version", "Profiles", "Fixes", "Report", "Turn off");

  private static final Pattern SUMMARY_ITEM = Pattern.compile("^- \\*\\*([^*]+):\\*\\* (.*)$");

  private final String readme = read(Path.of(System.getProperty("sterling.readme")));
  private final String configuration = guide("configuration.md");
  private final String tools = guide("tools.md");
  private final String zensical = read(Path.of(System.getProperty("sterling.zensical")));

  @TempDir Path dir;

  @Test
  void everySettingIsInTheSettingsReference() {
    String reference = section(configuration, "## Settings reference");

    assertThat(settings())
        .isNotEmpty()
        .allSatisfy(setting -> assertThat(reference).contains(setting));
  }

  @Test
  void everySettingHasAnEntryOfItsOwn() {
    assertThat(settings())
        .isNotEmpty()
        .allSatisfy(setting -> assertThat(configuration).contains("\n#### " + setting + "\n"));
  }

  @Test
  void settingEntriesGiveEachProfilesDefault() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply(SterlingPlugin.class);
    SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
    Matcher row =
        Pattern.compile("(?m)^\\| `([a-zA-Z.]+)` \\|")
            .matcher(section(configuration, "## Profile defaults"));
    List<String> checked = new ArrayList<>();
    while (row.find()) {
      String setting = row.group(1);
      Map<Profile, String> values = new LinkedHashMap<>();
      for (Profile profile : List.of(Profile.LENIENT, Profile.STANDARD, Profile.STRICT)) {
        sterling.getProfile().set(profile);
        values.put(profile, asDocumented(value(sterling, setting)));
      }
      String expected =
          Set.copyOf(values.values()).size() == 1
              ? values.get(Profile.STANDARD) + " in every profile"
              : values.entrySet().stream()
                  .map(entry -> "`" + entry.getKey().name() + "` " + entry.getValue())
                  .collect(Collectors.joining(", ", "from the profile: ", ""));
      assertThat(section(configuration, "#### `" + setting + "`"))
          .describedAs(setting)
          .contains("- **Default:** " + expected + "\n");
      checked.add(setting);
    }

    assertThat(checked).isNotEmpty();
  }

  @Test
  void everyGuidePageAndTheSecurityPolicyIsLinkedFromTheReadme() {
    Path readmeFile = Path.of(System.getProperty("sterling.readme"));

    assertThat(readmeFile.resolveSibling("SECURITY.md")).isRegularFile();
    assertThat(readme).contains("(SECURITY.md)").contains("<" + SITE + ">");
    // Every page in the site's nav, so a new one can't be left out.
    assertThat(navigation())
        .filteredOn(page -> !page.equals("index.md"))
        .allSatisfy(page ->
            assertThat(readme).contains("(" + SITE + page.replaceFirst("\\.md$", "/") + ")"));
    assertThat(guide("sterling-problem-matcher.json")).contains("\"problemMatcher\"");
  }

  @Test
  void siteLinksInTheReadmePointToPagesAndHeadingsThatExist() {
    Matcher url =
        Pattern.compile(Pattern.quote(SITE) + "(?:([a-z0-9-]+)/)?(?:#([^)\\s>]+))?")
            .matcher(withoutCodeBlocks(readme));
    List<String> checked = new ArrayList<>();
    while (url.find()) {
      Path page =
          Path.of(System.getProperty("sterling.guide"))
              .resolve((url.group(1) == null ? "index" : url.group(1)) + ".md");
      assertThat(page).describedAs(url.group()).isRegularFile();
      if (url.group(2) != null) {
        assertThat(anchors(read(page))).describedAs(url.group()).contains(url.group(2));
      }
      checked.add(url.group());
    }

    assertThat(checked).isNotEmpty();
    // Guide pages are linked as site URLs, never as repository paths; images are repository paths.
    assertThat(readme).doesNotContainPattern("\\]\\(docs/(?!assets/)");
  }

  @Test
  void theNewestCompatibilityRowListsTheVersionsSterlingPins() {
    List<CompatibilityRow> rows = compatibilityRows();
    assertThat(rows).isNotEmpty();

    assertThat(rows.get(0).versions())
        .containsExactly(
            ToolVersions.get("errorprone"),
            ToolVersions.get("nullaway"),
            ToolVersions.get("jspecify"),
            ToolVersions.get("spotbugs"),
            ToolVersions.get("jacoco"),
            ToolVersions.get("google-java-format"),
            ToolVersions.get("spotless"));
  }

  @Test
  void theNewestCompatibilityRowReachesTheCurrentRelease() {
    List<CompatibilityRow> rows = compatibilityRows();
    assertThat(rows).isNotEmpty();
    String current = read(Path.of(System.getProperty("sterling.versionFile"))).trim();

    // A row may name a release still to come, as when a pin moves before it.
    assertThat(release(rows.get(0).last()))
        .describedAs("the newest row ends at %s; Sterling is %s", rows.get(0).last(), current)
        .isGreaterThanOrEqualTo(release(current));
  }

  @Test
  void compatibilityRowsBoldWhatChangedAndLinkToItsUpgradeNotes() {
    List<CompatibilityRow> rows = compatibilityRows();
    assertThat(rows).hasSizeGreaterThan(1);
    String upgrading = guide("upgrading.md");

    for (int i = 0; i < rows.size() - 1; i++) {
      CompatibilityRow row = rows.get(i);
      CompatibilityRow older = rows.get(i + 1);
      assertThat(release(older.last()))
          .describedAs("%s follows %s", row.first(), older.last())
          .isLessThan(release(row.first()));
      for (int column = 0; column < row.versions().size(); column++) {
        boolean changed = !row.versions().get(column).equals(older.versions().get(column));
        assertThat(row.bold().get(column))
            .describedAs("bold in column %d of the row from %s", column + 2, row.first())
            .isEqualTo(changed);
      }
      // A patch release has no upgrade notes of its own, so its row links nowhere.
      String notes =
          upgrading
              .lines()
              .filter(line -> line.startsWith("## ") && line.endsWith(" to " + row.first()))
              .findFirst()
              .map(heading -> "upgrading.md#" + anchors(heading).get(0))
              .orElse(null);
      assertThat(row.link()).describedAs("the link from %s", row.first()).isEqualTo(notes);
    }
    CompatibilityRow oldest = rows.get(rows.size() - 1);
    assertThat(oldest.bold()).describedAs("the oldest row").doesNotContain(true);
  }

  // Rows like: | [0.3.0](upgrading.md#020-to-030) to 0.8.0 | **2.53.0** | 0.14.4 |, newest first.
  private static final Pattern COMPATIBILITY_ROW =
      Pattern.compile(
          "(?m)^\\| (?:\\[(\\d+\\.\\d+\\.\\d+)\\]\\(([^)]+)\\)|(\\d+\\.\\d+\\.\\d+))"
              + "(?: to (\\d+\\.\\d+\\.\\d+))? \\|(.+)\\|$");

  /** A row of the compatibility table: the releases it covers and the versions they pin. */
  private record CompatibilityRow(
      String first,
      String last,
      @Nullable String link,
      List<String> versions,
      List<Boolean> bold) {}

  private static List<CompatibilityRow> compatibilityRows() {
    Matcher row = COMPATIBILITY_ROW.matcher(guide("compatibility.md"));
    List<CompatibilityRow> rows = new ArrayList<>();
    while (row.find()) {
      String linked = row.group(1);
      String first = linked != null ? linked : Objects.requireNonNull(row.group(3));
      String last = row.group(4);
      List<String> cells = Stream.of(row.group(5).split("\\|")).map(String::strip).toList();
      rows.add(
          new CompatibilityRow(
              first,
              last != null ? last : first,
              row.group(2),
              cells.stream().map(cell -> cell.replaceAll("^\\*\\*(.+)\\*\\*$", "$1")).toList(),
              cells.stream().map(cell -> cell.startsWith("**")).toList()));
    }
    return rows;
  }

  // A release as one number that orders like the release, such as 8000 for 0.8.0.
  private static int release(String version) {
    Matcher parts = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)").matcher(version);
    assertThat(parts.matches()).describedAs("a release: %s", version).isTrue();
    return Integer.parseInt(parts.group(1)) * 1_000_000
        + Integer.parseInt(parts.group(2)) * 1_000
        + Integer.parseInt(parts.group(3));
  }

  @Test
  void thePlainGradlePageUsesTheVersionsSterlingPins() {
    assertThat(guide("plain-gradle.md"))
        .contains("googleJavaFormat(\"" + ToolVersions.get("google-java-format") + "\")")
        .contains("com.diffplug.spotless\") version \"" + ToolVersions.get("spotless") + "\"")
        .contains("error_prone_core:" + ToolVersions.get("errorprone"))
        .contains("nullaway:" + ToolVersions.get("nullaway"))
        .contains("org.jspecify:jspecify:" + ToolVersions.get("jspecify"))
        .contains("toolVersion = \"" + ToolVersions.get("spotbugs") + "\"")
        .contains("toolVersion = \"" + ToolVersions.get("jacoco") + "\"")
        .contains("net.ltgt.errorprone\") version \"" + catalogVersion("errorprone-gradle") + "\"")
        .contains("com.github.spotbugs\") version \"" + catalogVersion("spotbugs-gradle") + "\"");
  }

  @Test
  void pinnedVersionsTableMatchesTheVersionResource() {
    Map<String, String> expected = new LinkedHashMap<>();
    TOOL_NAMES.forEach((key, name) -> expected.put(name, ToolVersions.get(key)));

    Map<String, String> table = new LinkedHashMap<>();
    Matcher row =
        Pattern.compile("(?m)^\\| ([^|]+?) \\| ([0-9][^|\\s]*) \\|$")
            .matcher(section(tools, "## Pinned tool versions"));
    while (row.find()) {
      table.put(row.group(1), row.group(2));
    }

    assertThat(table).containsExactlyInAnyOrderEntriesOf(expected);
  }

  @Test
  void jspecifyCoordinatesUseThePinnedVersion() {
    Matcher coordinate =
        Pattern.compile("org\\.jspecify:jspecify:([0-9][^\"\\s)`]*)").matcher(readme + allGuides());
    List<String> versions = new ArrayList<>();
    while (coordinate.find()) {
      versions.add(coordinate.group(1));
    }

    assertThat(versions).isNotEmpty().containsOnly(ToolVersions.get("jspecify"));
  }

  @Test
  void spotbugsAnnotationsUseThePinnedVersion() {
    Matcher coordinate =
        Pattern.compile("com\\.github\\.spotbugs:spotbugs-annotations:([0-9][^\"\\s)`]*)")
            .matcher(readme + allGuides());
    List<String> versions = new ArrayList<>();
    while (coordinate.find()) {
      versions.add(coordinate.group(1));
    }

    assertThat(versions).isNotEmpty().containsOnly(ToolVersions.get("spotbugs"));
  }

  @Test
  void everyToolPageOpensWithTheSameSummary() {
    assertThat(TOOL_PAGES.keySet())
        .allSatisfy(page ->
            assertThat(summary(guide(page)).keySet())
                .describedAs(page)
                .containsExactlyElementsOf(SUMMARY_LABELS));
  }

  @Test
  void toolPageSummariesNameTheVersionsSterlingPins() {
    TOOL_PAGES.forEach((page, keys) -> {
      String version = summary(guide(page)).getOrDefault("Version", "");
      for (String key : keys) {
        assertThat(version)
            .describedAs(page)
            .contains(TOOL_NAMES.get(key) + " " + ToolVersions.get(key));
      }
    });
  }

  @Test
  void profileTableMatchesEachProfilesDefaults() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply(SterlingPlugin.class);
    SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
    // Rows like: | `coverage.branch` | 0 | 70 | 85 |, in LENIENT, STANDARD, STRICT order.
    Matcher row =
        Pattern.compile("(?m)^\\| `([a-zA-Z.]+)` \\| ([^|]+) \\| ([^|]+) \\| ([^|]+) \\|$")
            .matcher(section(configuration, "## Profile defaults"));
    List<String> checked = new ArrayList<>();
    while (row.find()) {
      String setting = row.group(1);
      List<Profile> columns = List.of(Profile.LENIENT, Profile.STANDARD, Profile.STRICT);
      for (int column = 0; column < columns.size(); column++) {
        Profile profile = columns.get(column);
        sterling.getProfile().set(profile);
        assertThat(row.group(column + 2).trim())
            .describedAs(setting + " in " + profile)
            .isEqualTo(asDocumented(value(sterling, setting)));
      }
      checked.add(setting);
    }

    assertThat(checked).isNotEmpty();
  }

  @Test
  void whatFailsTheBuildFollowsEachProfilesDefaults() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply(SterlingPlugin.class);
    SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
    // The rules the section states, applied to each profile's settings.
    Map<String, Function<SterlingExtension, String>> rows = new LinkedHashMap<>();
    rows.put("An Error Prone check at error level", s -> errorProne(s, compileError(s)));
    rows.put("An Error Prone check at warning level", s -> errorProne(s, compileWarning(s)));
    rows.put(
        "A NullAway finding in `@NullMarked` code",
        s -> errorProne(s, on(s, "nullAway.enabled") ? compileError(s) : "Not checked"));
    rows.put(
        "A NullAway finding in generics, arrays or varargs (JSpecify mode)",
        s ->
            errorProne(
                s,
                on(s, "nullAway.enabled") && on(s, "nullAway.jspecifyMode")
                    ? compileError(s)
                    : "Not checked"));
    rows.put("A javac warning, such as `[removal]`", DocsTest::compileWarning);
    rows.put("A file google-java-format would change", s -> gate(s, "format.enabled", "Fails"));
    rows.put(
        "A SpotBugs finding at medium or high confidence",
        s -> gate(s, "spotbugs.enabled", "Fails"));
    rows.put(
        "Coverage below the instruction / branch thresholds",
        s ->
            gate(
                s,
                "coverage.enabled",
                "Fails below "
                    + value(s, "coverage.instruction")
                    + "% / "
                    + value(s, "coverage.branch")
                    + "%"));
    rows.put("A failing test", s -> "Fails");
    // Rows like: | A failing test | Fails | Fails | Fails |, in LENIENT, STANDARD, STRICT order.
    Matcher row =
        Pattern.compile("(?m)^\\| ([^|]+) \\| ([^|]+) \\| ([^|]+) \\| ([^|]+) \\|$")
            .matcher(section(configuration, "## What fails the build"));
    List<String> documented = new ArrayList<>();
    while (row.find()) {
      String finding = row.group(1);
      if ("Finding".equals(finding)) {
        continue;
      }
      Function<SterlingExtension, String> expected =
          Objects.requireNonNull(rows.get(finding), () -> "No rule for the row: " + finding);
      List<Profile> columns = List.of(Profile.LENIENT, Profile.STANDARD, Profile.STRICT);
      for (int column = 0; column < columns.size(); column++) {
        Profile profile = columns.get(column);
        sterling.getProfile().set(profile);
        assertThat(row.group(column + 2).trim())
            .describedAs(finding + " in " + profile)
            .isEqualTo(expected.apply(sterling));
      }
      documented.add(finding);
    }

    assertThat(documented).containsExactlyElementsOf(rows.keySet());
  }

  @Test
  void profilePickerTablesHaveAColumnPerProfile() {
    Matcher list =
        Pattern.compile("const TABLES = \\[([^\\]]*)\\];")
            .matcher(guide("assets/profile-picker.js"));
    assertThat(list.find()).describedAs("TABLES in profile-picker.js").isTrue();
    List<String> ids =
        Pattern.compile("\"([a-z0-9-]+)\"")
            .matcher(list.group(1))
            .results()
            .map(id -> id.group(1))
            .toList();
    assertThat(ids)
        .isNotEmpty()
        .allSatisfy(id -> {
          String heading =
              configuration
                  .lines()
                  .filter(line -> line.startsWith("## ") && anchors(line).equals(List.of(id)))
                  .findFirst()
                  .orElseThrow(() -> new AssertionError("No heading for #" + id));
          assertThat(section(configuration, heading))
              .describedAs(heading)
              .containsPattern(
                  "(?m)^\\| [^|]+ \\| `LENIENT` \\| `STANDARD`[^|]* \\| `STRICT` \\|$");
        });
  }

  @Test
  void brandCssStylesAHeadingsTableOrListOnlyWhereItFollowsTheHeading() {
    // A rule like "h2#tool-versions + table" stops matching, silently, if a paragraph comes
    // between. A rule scoped to a page by its title, "h1#sterling", looks at that page only.
    Set<HeadingRule> rules =
        Pattern.compile(
                "(?:\\.md-typeset:has\\(> h1#([a-z0-9-]+)\\) )?h2#([a-z0-9-]+) \\+ "
                    + "(ul|table|:is\\(table|\\.md-typeset__scrollwrap)")
            .matcher(guide("assets/brand.css"))
            .results()
            .map(rule ->
                new HeadingRule(
                    Objects.requireNonNullElse(rule.group(1), ""),
                    rule.group(2),
                    rule.group(3).equals("ul") ? "- " : "| "))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    assertThat(rules.stream().map(HeadingRule::id))
        .contains("profile-defaults", "tool-versions", "what-to-remove", "where-next");

    for (HeadingRule rule : rules) {
      List<String> next =
          guidePages().stream()
              .map(DocsTest::read)
              .filter(page -> rule.page().isEmpty() || title(page).equals(rule.page()))
              .flatMap(page -> nextLines(page, rule.id()).stream())
              .toList();
      assertThat(next).describedAs("a '## ' heading for %s", rule).hasSize(1);
      assertThat(next.get(0)).describedAs("the line after %s", rule).startsWith(rule.block());
    }
  }

  /** A brand.css rule that styles the table or list straight after a heading. */
  private record HeadingRule(String page, String id, String block) {}

  // The anchor of a page's "# " title.
  private static String title(String markdown) {
    return markdown
        .lines()
        .filter(line -> line.startsWith("# "))
        .findFirst()
        .map(line -> anchors(line).get(0))
        .orElse("");
  }

  // The first non-blank line after each "## " heading whose anchor is id.
  private static List<String> nextLines(String markdown, String id) {
    List<String> lines = markdown.lines().toList();
    List<String> next = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      if (lines.get(i).startsWith("## ") && anchors(lines.get(i)).equals(List.of(id))) {
        lines.stream()
            .skip(i + 1L)
            .filter(line -> !line.isBlank())
            .findFirst()
            .ifPresent(next::add);
      }
    }
    return next;
  }

  private static boolean on(SterlingExtension sterling, String setting) {
    return (Boolean) value(sterling, setting);
  }

  private static String errorProne(SterlingExtension sterling, String outcome) {
    return on(sterling, "errorProne.enabled") ? outcome : "Not checked";
  }

  private static String compileError(SterlingExtension sterling) {
    return on(sterling, "errorProne.errorsAsWarnings") ? "Warns" : "Fails";
  }

  private static String compileWarning(SterlingExtension sterling) {
    return on(sterling, "errorProne.warningsAsErrors") ? "Fails" : "Warns";
  }

  // A verification task fails the build only through check, which attachToCheck wires to the gate.
  private static String gate(SterlingExtension sterling, String enabled, String fails) {
    if (!on(sterling, enabled)) {
      return "Not checked";
    }
    return on(sterling, "attachToCheck") ? fails : "`stlCheck` fails; `build` passes";
  }

  @Test
  void stlInfoSampleMatchesWhatStlInfoPrints() throws IOException {
    Project project = ProjectBuilder.builder().withName("orders").build();
    project.getPluginManager().apply(SterlingPlugin.class);
    SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
    // The sample is a Spring Boot service with an integration test suite, one disabled check, one
    // exclude, a Java 25 toolchain and 3 of its 7 packages @NullMarked.
    sterling.getErrorProne().disable("UnusedVariable");
    sterling.getCoverage().getExcludes().add("com/example/Legacy*");
    SterlingInfoTask task = sampleTask(project);
    task.getCoverageTestTasks().set(List.of("test", "integrationTest"));
    task.getExcludesMainClass().set(true);

    Matcher block =
        Pattern.compile("(?s)```\\nSterling [^\\n]*\\n(.*?)\\n```").matcher(guide("tasks.md"));
    assertThat(block.find()).describedAs("stlInfo sample in tasks.md").isTrue();
    String rendered = task.render("25");

    // The first line is Sterling's own release version.
    assertThat(block.group(1)).isEqualTo(rendered.substring(rendered.indexOf('\n') + 1));
  }

  @Test
  void tourStlInfoSamplesMatchWhatStlInfoPrints() throws IOException {
    String tour = guide("tour.md");
    int toolsOff = tour.indexOf("### Turning tools off");
    int strictness = tour.indexOf("### One setting for strictness");
    assertThat(toolsOff).describedAs("tour's tools-off section").isLessThan(strictness);
    // A sample ends at the end of its block or, before another command, at a blank line.
    Matcher sample =
        Pattern.compile("(?s)```console\\n\\$ ./gradlew -q stlInfo([^\\n]*)\\n(.*?)\\n(?:\\n|```)")
            .matcher(tour);
    int checked = 0;
    while (sample.find()) {
      String arguments = sample.group(1).strip();
      // The tour's billing service: a Java 25 toolchain, 1 of its 2 packages @NullMarked, and
      // coverage measured by the test suite.
      Project project =
          ProjectBuilder.builder()
              .withName("billing")
              .withProjectDir(Files.createDirectories(dir.resolve("tour" + checked)).toFile())
              .build();
      project.getPluginManager().apply(SterlingPlugin.class);
      SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
      Matcher profile = Pattern.compile("-Psterling\\.profile=(\\w+)").matcher(arguments);
      if (profile.find()) {
        sterling.getProfile().set(Profile.parse(profile.group(1)));
      }
      if (sample.start() > toolsOff && sample.start() < strictness) {
        sterling.getFormat().getEnabled().set(false);
        sterling.getErrorProne().getEnabled().set(false);
        sterling.getNullAway().getEnabled().set(false);
        sterling.getSpotbugs().getEnabled().set(false);
        sterling.getCoverage().getEnabled().set(false);
      }
      SterlingInfoTask task =
          sampleTask(project, dir.resolve("tour" + checked + "/src/main/java"), 2, 1);
      task.getCoverageTestTasks().set(List.of("test"));

      // Sterling's own release version is set by hand after each release, as in tasks.md.
      assertThat(task.render("25").lines().skip(1).toList())
          .describedAs("stlInfo %s in tour.md", arguments)
          .containsAll(
              sample.group(2).lines().filter(line -> !line.startsWith("Sterling ")).toList());
      checked++;
    }
    assertThat(checked).describedAs("stlInfo samples in tour.md").isEqualTo(3);
  }

  @Test
  void theHomepageHeroQuotesTheTour() {
    List<String> tour = guide("tour.md").lines().map(String::strip).toList();
    Matcher line =
        Pattern.compile(
                "<span class=\"sterling-hero__line[^\"]*\">(.*?)</span>(?:</code></pre>)?$",
                Pattern.MULTILINE)
            .matcher(guide("overrides/main.html"));
    List<String> lines = new ArrayList<>();
    while (line.find()) {
      lines.add(
          line.group(1)
              .replaceAll("<[^>]+>", "")
              .replace("&lt;", "<")
              .replace("&gt;", ">")
              .replace("&amp;", "&")
              .strip());
    }

    assertThat(lines)
        .describedAs("the hero's example lines in overrides/main.html")
        .hasSizeGreaterThan(40)
        // The hero adds "$ " to commands, and drops the "> " before a request to an agent.
        .allSatisfy(shown ->
            assertThat(tour)
                .describedAs("tour.md")
                .anyMatch(told ->
                    told.startsWith(shown)
                        || told.equals("> " + shown)
                        || shown.equals("$ " + told)));
  }

  @Test
  void eachHomepageHeroTabShowsItsExample() {
    String hero = guide("overrides/main.html");
    List<String> tabs = values(hero, "name=\"sterling-demo\" value=\"([a-z]+)\"");

    assertThat(tabs).isNotEmpty();
    assertThat(values(hero, "data-demo=\"([a-z]+)\"")).isEqualTo(tabs);
    assertThat(
            values(
                guide("assets/brand.css"),
                ":has\\(\\[value=\"([a-z]+)\"\\]:checked\\) \\[data-demo=\"\\1\"\\]"))
        .isEqualTo(tabs);
  }

  private static List<String> values(String text, String pattern) {
    return Pattern.compile(pattern).matcher(text).results().map(found -> found.group(1)).toList();
  }

  @Test
  void theHomepageHeroFactsMatchTheDocs() {
    Matcher block =
        Pattern.compile("(?ms)^```kotlin.*?$(.*?)^```$").matcher(guide("plain-gradle.md"));
    long lines =
        block
            .results()
            .flatMap(script -> script.group(1).lines())
            .map(String::strip)
            .filter(line -> !line.isEmpty() && !line.startsWith("//"))
            .count();
    Matcher build =
        Pattern.compile(
                "(?m)^\\| Clean build, warm daemon \\| ([\\d.]+) s \\| ([\\d.]+) s \\|.*\\| ([\\d.]+) s \\| [\\d.]+ s \\|$")
            .matcher(guide("performance.md"));
    assertThat(build.find()).describedAs("the warm clean build in performance.md").isTrue();
    BigDecimal without = new BigDecimal(build.group(1));
    BigDecimal buildLogic = new BigDecimal(build.group(2)).subtract(without);
    BigDecimal added = new BigDecimal(build.group(3)).subtract(without);

    assertThat(guide("overrides/main.html"))
        .contains("<b>1 line</b> instead of " + lines / 10 * 10 + "+ lines of Gradle scripts")
        .contains("<b>" + TOOLS_IN_JSON.size() + " tools</b> with one version to upgrade")
        .contains(
            "<b>+"
                + added
                + " s</b> on a clean build, against +"
                + buildLogic
                + " s with <code>build-logic</code>");
    for (String page : List.of(readme, guide("index.md"), guide("performance.md"))) {
      assertThat(page)
          .contains("Sterling adds " + added + " seconds to a clean build of Spring PetClinic")
          .contains(" add " + buildLogic + " seconds");
    }
  }

  @Test
  void troubleshootingQuotesSterlingsOwnErrors() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply("java");
    project.getPluginManager().apply(SterlingPlugin.class);
    SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
    project.getTasks().register("integrationTest", org.gradle.api.tasks.testing.Test.class);
    sterling.getCoverage().getTestTasks().set(Set.of("integTest"));
    ToolchainCheckTask toolchain =
        project.getTasks().register("toolchain17", ToolchainCheckTask.class).get();
    toolchain.getLanguageVersion().set(17);
    ErrorsAsWarnings bothSeverities =
        new ErrorsAsWarnings(
            project.provider(() -> true),
            project.provider(() -> true),
            project.provider(() -> true));

    // Each with the example values the page uses.
    List<String> messages =
        List.of(
            messageOf(() -> SterlingPlugin.checkDaemonJvm(JavaVersion.VERSION_17)),
            messageOf(toolchain::check),
            Spotbugs.FULL_PLUGIN_MESSAGE,
            Formatting.duplicateStepMessage(false),
            Formatting.secondFormatterMessage("project ':api'", "palantirJavaFormat()", true),
            Formatting.secondFormatterMessage("project ':api'", "palantirJavaFormat()", false),
            messageOf(() -> Profile.parse("relaxed")),
            messageOf(() ->
                Validation.percent(project.provider(() -> 800), "coverage.instruction").get()),
            messageOf(() ->
                Validation.notEmpty(project.provider(() -> ""), "coverage.newCodeFrom").get()),
            messageOf(bothSeverities::isEnabled),
            messageOf(() -> Coverage.countedTests(project.getTasks(), sterling.getCoverage())),
            CompileFindings.warningsFailMessage(1, true, "build/sterling/findings.json"),
            Fix.conflictMessage(":stlFix", List.of(":stlLint")),
            Spotbugs.ignoredFilterMessage("stlBugs", "project ':api'"),
            SpotbugsBaselineTask.NO_BASELINE,
            CoverageSummaryTask.NO_TESTS,
            CoverageDataTask.noDataMessage(List.of(":integration-tests")),
            CoverageNewCodeTask.noReportMessage("origin/main"));

    // Each message ends with its entry's link, and that entry quotes the rest of it.
    String page = guide("troubleshooting.md");
    Pattern linked =
        Pattern.compile("(?s)(.*) See " + Pattern.quote(Troubleshooting.PAGE) + "#([a-z0-9-]+)");
    assertThat(messages)
        .allSatisfy(message -> {
          Matcher parts = linked.matcher(message);
          assertThat(parts.matches()).describedAs(message).isTrue();
          assertThat(entry(page, parts.group(2)))
              .describedAs(parts.group(2))
              .contains("```text\n" + parts.group(1) + "\n```");
        });
  }

  @Test
  void everyTroubleshootingLinkNamesAnEntry() {
    List<String> anchors = anchors(guide("troubleshooting.md"));

    assertThat(Troubleshooting.values())
        .allSatisfy(entry -> assertThat(anchors).contains(entry.anchor()));
  }

  // The section under the heading with this anchor, up to the next heading.
  private static String entry(String page, String anchor) {
    String heading =
        page.lines()
            .filter(line -> line.startsWith("#") && anchors(line).equals(List.of(anchor)))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No heading for #" + anchor));
    return section(page, heading);
  }

  // The message of the exception an action throws.
  private static String messageOf(ThrowingCallable action) {
    Throwable thrown = catchThrowable(action);
    assertThat(thrown).isNotNull();
    return Objects.requireNonNull(thrown.getMessage());
  }

  @Test
  void jsonSampleMatchesWhatStlInfoJsonPrints() throws IOException {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply("java");
    project.getPluginManager().apply(SterlingPlugin.class);
    SterlingExtension sterling = project.getExtensions().getByType(SterlingExtension.class);
    // The sample: sterling.profile=standard, one disabled check, a Java 25 toolchain, 3 of 7
    // packages @NullMarked.
    sterling.getErrorProne().disable("UnusedVariable");
    SterlingInfoTask task = sampleTask(project);
    task.getProfileProperty().set("standard");

    Matcher sample =
        Pattern.compile("(?s)```json\\n(\\{\\s*\"schemaVersion\".*?)\\n```").matcher(configuration);
    assertThat(sample.find()).describedAs("stlInfo --json sample").isTrue();
    // Sterling's own release version isn't checked: JSON has no comment for release-please's
    // marker.
    Pattern sterlingVersion = Pattern.compile("\"sterling\":\"[^\"]*\"");
    assertThat(
            sterlingVersion.matcher(compactJson(sample.group(1))).replaceFirst("\"sterling\":\"\""))
        .isEqualTo(
            sterlingVersion.matcher(task.renderJson("25")).replaceFirst("\"sterling\":\"\""));
  }

  /**
   * Drops the whitespace outside strings, so a sample laid out for reading compares as one line.
   */
  private static String compactJson(String json) {
    StringBuilder compact = new StringBuilder(json.length());
    boolean inString = false;
    for (int i = 0; i < json.length(); i++) {
      char c = json.charAt(i);
      if (inString) {
        compact.append(c);
        if (c == '\\' && i + 1 < json.length()) {
          compact.append(json.charAt(++i));
        } else if (c == '"') {
          inString = false;
        }
      } else if (!Character.isWhitespace(c)) {
        compact.append(c);
        inString = c == '"';
      }
    }
    return compact.toString();
  }

  // stlInfo for the samples' project: a Java 25 toolchain, and 3 of 7 main packages @NullMarked.
  private SterlingInfoTask sampleTask(Project project) throws IOException {
    return sampleTask(project, dir.resolve("src/main/java"), 7, 3);
  }

  // A stlInfo task on a Java 25 toolchain whose main sources have the given packages, the first
  // `marked` of them @NullMarked.
  private static SterlingInfoTask sampleTask(Project project, Path source, int packages, int marked)
      throws IOException {
    for (int i = 1; i <= packages; i++) {
      Path pkg = Files.createDirectories(source.resolve("app/p" + i));
      Files.writeString(pkg.resolve("A.java"), "package app.p" + i + ";\nclass A {}\n");
      if (i <= marked) {
        Files.writeString(
            pkg.resolve("package-info.java"),
            "@org.jspecify.annotations.NullMarked\npackage app.p" + i + ";\n");
      }
    }
    SterlingInfoTask task =
        project.getTasks().named(SterlingPlugin.INFO, SterlingInfoTask.class).get();
    task.getJavaToolchain().set("25");
    task.getPackagesCounted().set(true);
    task.getMainSourceDirectories().from(source.toFile());
    return task;
  }

  // A version from gradle/libs.versions.toml, by its key.
  private static String catalogVersion(String key) {
    Matcher version =
        Pattern.compile("(?m)^" + Pattern.quote(key) + " = \"([^\"]+)\"")
            .matcher(read(Path.of(System.getProperty("sterling.catalog"))));
    assertThat(version.find()).describedAs(key).isTrue();
    return version.group(1);
  }

  @Test
  void everyJsonKeyIsDocumented() {
    String section = section(configuration, "## Reading the configuration as JSON");
    List<String> keys =
        JsonSchemas.declaredKeys("stl-info.v1.schema.json").stream()
            // Each tool's object is documented through its keys.
            .filter(key -> !TOOLS_IN_JSON.contains(key))
            .toList();

    // A key named after a setting is documented by the setting's own entry.
    assertThat(keys)
        .isNotEmpty()
        .allSatisfy(key ->
            assertThat(
                    section.contains("| `" + key + "` |")
                        || configuration.contains("\n#### `" + key + "`\n"))
                .describedAs(key)
                .isTrue());
  }

  @Test
  void migratingCoversSpringsSnippetAndABuildLogicConventionPlugin() {
    String migrating = guide("migrating.md");

    assertThat(migrating)
        .contains("## What to remove")
        .contains("## From Spring's NullAway snippet")
        .contains("## From a build-logic convention plugin")
        .contains("io.spring.nullability")
        .contains("disableAllChecks")
        .contains("RequireExplicitNullMarking")
        .contains("JSpecify mode");
    // The checklist moved out of adopting.md, which points to it.
    assertThat(guide("adopting.md"))
        .contains("(migrating.md)")
        .doesNotContain("`removeUnusedImports()`");
  }

  @Test
  void upgradingHasASectionForTheCurrentMinorRelease() {
    String upgrading = guide("upgrading.md");
    Matcher heading =
        Pattern.compile("(?m)^## (\\d+)\\.(\\d+)\\.\\d+ to (\\d+)\\.(\\d+)\\.0$")
            .matcher(upgrading);
    assertThat(heading.find()).describedAs("a '## X to Y' section").isTrue();
    // Newest first: the first section's target is the newest release with notes.
    int[] newest = {Integer.parseInt(heading.group(3)), Integer.parseInt(heading.group(4))};
    String[] current =
        read(Path.of(System.getProperty("sterling.versionFile"))).trim().split("\\.");
    int[] released = {Integer.parseInt(current[0]), Integer.parseInt(current[1])};

    assertThat(newest[0] * 1000 + newest[1])
        .describedAs(
            "newest section %d.%d vs version %s", newest[0], newest[1], String.join(".", current))
        .isGreaterThanOrEqualTo(released[0] * 1000 + released[1]);
    assertThat(section(upgrading, heading.group(0))).contains("Can add findings");
    assertThat(section(upgrading, "## 0.1.0 to 0.2.0"))
        .contains("CheckContracts")
        .contains("HandleTestAssertionLibraries")
        .contains("Application*")
        .contains("google-java-format is unchanged");
  }

  @Test
  void guideLinksPointToPagesAndHeadingsThatExist() throws IOException {
    Path readmeFile = Path.of(System.getProperty("sterling.readme"));
    List<Path> pages = new ArrayList<>(List.of(readmeFile));
    pages.addAll(guidePages());
    Pattern link = Pattern.compile("\\]\\(([^)#:\\s]*\\.md)?(?:#([^)\\s]+))?\\)");
    for (Path page : pages) {
      Matcher matcher = link.matcher(withoutCodeBlocks(read(page)));
      while (matcher.find()) {
        Path target =
            matcher.group(1) == null
                ? page
                : Objects.requireNonNull(page.getParent()).resolve(matcher.group(1)).normalize();
        if (matcher.group(1) == null && matcher.group(2) == null) {
          continue;
        }
        assertThat(target)
            .describedAs(page.getFileName() + " -> " + matcher.group())
            .isRegularFile();
        if (matcher.group(2) != null) {
          assertThat(anchors(read(target)))
              .describedAs(page.getFileName() + " -> " + matcher.group())
              .contains(matcher.group(2));
        }
      }
    }
  }

  @Test
  void theSiteNavigationListsEveryPublishedPage() throws IOException {
    Path docs = Path.of(System.getProperty("sterling.guide"));
    List<String> navigation = navigation();
    List<String> excluded = excludedDirectories();
    List<String> published;
    try (Stream<Path> files = Files.walk(docs)) {
      published =
          files
              .filter(file -> file.toString().endsWith(".md"))
              .map(file -> docs.relativize(file).toString().replace('\\', '/'))
              .filter(page -> excluded.stream().noneMatch(page::startsWith))
              .sorted()
              .toList();
    }

    assertThat(navigation)
        .describedAs("nav entries in zensical.toml")
        .isNotEmpty()
        .allSatisfy(page ->
            assertThat(docs.resolve(page)).describedAs("nav entry " + page).isRegularFile());
    assertThat(published)
        .describedAs("pages outside the excluded directories %s", excluded)
        .containsExactlyInAnyOrderElementsOf(navigation);
  }

  @Test
  void guidePagesUseNoMarkdownThatOnlyTheSiteRenders() {
    assertThat(guidePages())
        .isNotEmpty()
        .allSatisfy(page ->
            assertThat(withoutCodeBlocks(read(page)).lines().filter(DocsTest::isSiteOnly))
                .describedAs(page.getFileName().toString())
                .isEmpty());
  }

  @Test
  void listContinuationsUseFourSpaces() {
    assertThat(guidePages())
        .isNotEmpty()
        .allSatisfy(page ->
            assertThat(shortIndentListBlocks(read(page)))
                .describedAs(page.getFileName().toString())
                .isEmpty());
  }

  @Test
  void llmsTxtListsEveryPageWithItsDescription() {
    Matcher sections =
        Pattern.compile("(?ms)^\\[project\\.plugins\\.llmstxt\\.sections\\]\\n(.*?)(?=^\\[|\\z)")
            .matcher(zensical);
    assertThat(sections.find()).describedAs("llms.txt's sections in zensical.toml").isTrue();
    Matcher table =
        Pattern.compile("(?ms)^\\[project\\.extra\\.descriptions\\]\\n(.*?)^\\[").matcher(zensical);
    assertThat(table.find()).describedAs("descriptions in zensical.toml").isTrue();
    Map<String, String> descriptions = new LinkedHashMap<>();
    Matcher entry = Pattern.compile("(?m)^([a-z-]+) = \"([^\"]*)\"$").matcher(table.group(1));
    while (entry.find()) {
      descriptions.put(entry.group(1), entry.group(2));
    }
    List<String> expected =
        navigation().stream()
            .map(page ->
                "{ \""
                    + page
                    + "\" = \""
                    + descriptions.getOrDefault(page.replaceFirst("\\.md$", ""), "<no description>")
                    + "\" }")
            .toList();
    assertThat(values(sections.group(1), "(?m)^ *(\\{ \"[^\"]+\" = \"[^\"]*\" \\}),?$"))
        .isEqualTo(expected);
  }

  // Python-Markdown needs 4 spaces to keep a block or nested list inside a list item; GitHub
  // accepts fewer, but the site then splits the list or numbers the sub-items as steps.
  private static List<String> shortIndentListBlocks(String markdown) {
    Pattern shortIndentBlock = Pattern.compile("^ {1,3}(?:```|> \\[!|[-*+] |\\d+\\. ).*");
    List<String> matches = new ArrayList<>();
    boolean inCode = false;
    for (String line : markdown.lines().toList()) {
      if (!inCode && shortIndentBlock.matcher(line).matches()) {
        matches.add(line);
      }
      if (line.stripLeading().startsWith("```")) {
        inCode = !inCode;
      }
    }
    return matches;
  }

  // Admonitions, content tabs and snippet includes: clutter on GitHub and in raw fetches.
  private static boolean isSiteOnly(String line) {
    String start = line.stripLeading();
    return start.startsWith("!!!")
        || start.startsWith("???")
        || start.startsWith("=== \"")
        || line.contains("--8<--");
  }

  // The pages named in zensical.toml's nav, as paths relative to docs/.
  private List<String> navigation() {
    Matcher nav = Pattern.compile("(?ms)^nav = \\[(.*?)^\\]").matcher(zensical);
    assertThat(nav.find()).describedAs("nav in zensical.toml").isTrue();
    Matcher page = Pattern.compile("= \"([^\"]+\\.md)\"").matcher(nav.group(1));
    List<String> pages = new ArrayList<>();
    while (page.find()) {
      pages.add(page.group(1));
    }
    return pages;
  }

  // The directories exclude_docs lists, such as "/plans/", as "plans/".
  private List<String> excludedDirectories() {
    Matcher block = Pattern.compile("(?ms)^exclude_docs = \"\"\"(.*?)\"\"\"").matcher(zensical);
    assertThat(block.find()).describedAs("exclude_docs in zensical.toml").isTrue();
    return block
        .group(1)
        .lines()
        .map(String::strip)
        .filter(pattern -> pattern.startsWith("/") && pattern.endsWith("/"))
        .map(pattern -> pattern.substring(1))
        .toList();
  }

  // GitHub's heading anchors: lower case, punctuation dropped, spaces as hyphens.
  private static List<String> anchors(String markdown) {
    return withoutCodeBlocks(markdown)
        .lines()
        .filter(line -> line.startsWith("#"))
        .map(line -> line.replaceFirst("^#+\\s*", "").toLowerCase(java.util.Locale.ROOT))
        .map(text -> text.replaceAll("[^a-z0-9 _-]", "").replace(' ', '-'))
        .toList();
  }

  private static String withoutCodeBlocks(String markdown) {
    return markdown.replaceAll("(?s)```.*?```", "");
  }

  // Each setting as the settings reference writes it: "coverage.instruction",
  // "errorProne.disable(...)".
  static List<String> settings() {
    List<String> settings = new ArrayList<>();
    for (Method method : SterlingExtension.class.getMethods()) {
      String property = propertyName(method);
      if (property == null) {
        continue;
      }
      Class<?> type = method.getReturnType();
      if (SterlingExtension.class.getPackage().equals(type.getPackage())) {
        for (Method nested : type.getMethods()) {
          String leaf = propertyName(nested);
          if (leaf != null) {
            settings.add("`" + property + "." + leaf + "`");
          } else if (isOwnAction(nested)) {
            settings.add("`" + property + "." + nested.getName() + "(...)`");
          }
        }
      } else {
        settings.add("`" + property + "`");
      }
    }
    return settings;
  }

  private static @Nullable String propertyName(Method method) {
    boolean getter =
        method.getName().startsWith("get")
            && method.getParameterCount() == 0
            && method.getDeclaringClass() != Object.class;
    return getter ? Introspector.decapitalize(method.getName().substring(3)) : null;
  }

  private static boolean isOwnAction(Method method) {
    return SterlingExtension.class.getPackage().equals(method.getDeclaringClass().getPackage())
        && !Modifier.isStatic(method.getModifiers());
  }

  // A setting's value through its getters: "coverage.branch" is getCoverage().getBranch().get().
  private static Object value(Object target, String setting) {
    Object current = target;
    for (String part : setting.split("\\.", -1)) {
      try {
        current =
            current
                .getClass()
                .getMethod("get" + Character.toUpperCase(part.charAt(0)) + part.substring(1))
                .invoke(current);
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("No setting " + setting, e);
      }
    }
    return ((org.gradle.api.provider.Provider<?>) current).get();
  }

  // How the table writes a value: enum constants in backticks, everything else as is.
  private static String asDocumented(Object value) {
    return value instanceof Enum<?> constant ? "`" + constant.name() + "`" : String.valueOf(value);
  }

  // The list straight after a page's title, by label: "- **Task:** `stlLint`" is Task.
  private static Map<String, String> summary(String page) {
    Map<String, String> items = new LinkedHashMap<>();
    String label = "";
    for (String line : page.lines().skip(2).takeWhile(row -> !row.isBlank()).toList()) {
      Matcher item = SUMMARY_ITEM.matcher(line);
      if (item.matches()) {
        label = item.group(1);
        items.put(label, item.group(2));
      } else {
        items.merge(label, line.strip(), (text, more) -> text + " " + more);
      }
    }
    return items;
  }

  private static String section(String doc, String heading) {
    int start = doc.indexOf("\n" + heading + "\n");
    assertThat(start).describedAs(heading).isNotNegative();
    int end = doc.indexOf("\n#", start + heading.length() + 2);
    return doc.substring(start, end < 0 ? doc.length() : end);
  }

  private static String guide(String name) {
    return read(Path.of(System.getProperty("sterling.guide")).resolve(name));
  }

  private static String allGuides() {
    return guidePages().stream().map(DocsTest::read).collect(Collectors.joining("\n"));
  }

  // docs/ also holds the plans directory, which is not part of the guide.
  private static List<Path> guidePages() {
    try (Stream<Path> pages = Files.list(Path.of(System.getProperty("sterling.guide")))) {
      return pages
          .filter(Files::isRegularFile)
          .filter(page -> page.getFileName().toString().endsWith(".md"))
          .sorted()
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
