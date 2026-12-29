package dev.balakmran.sterling.evals.grade.world;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** One line of {@code stlInfo --json}, as the schema describes it, for tests. */
final class InfoLines {
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private String sterling = "99.0.0";
  private String project = ":";
  private String projectDir = ".";
  private String profile = "STANDARD";
  private @Nullable String profileProperty;
  private String style = "GOOGLE";
  private @Nullable String ratchetFrom;
  private int instruction = 60;
  private int branch = 50;
  private @Nullable String newCodeFrom;
  private @Nullable String lintNewCodeFrom;
  private @Nullable String baselineFile;
  private String spotbugsEffort = "DEFAULT";
  private String coverageReport = "build/reports/jacoco/test/jacocoTestReport.xml";
  private int packages = -1;
  private int marked;
  private String[] unmarked = {};

  static InfoLines line() {
    return new InfoLines();
  }

  InfoLines sterling(String value) {
    sterling = value;
    return this;
  }

  InfoLines project(String path, String directory) {
    project = path;
    projectDir = directory;
    return this;
  }

  InfoLines profile(String resolved, @Nullable String property) {
    profile = resolved;
    profileProperty = property;
    return this;
  }

  InfoLines style(String value) {
    style = value;
    return this;
  }

  InfoLines ratchetFrom(@Nullable String value) {
    ratchetFrom = value;
    return this;
  }

  InfoLines newCodeFrom(@Nullable String value) {
    newCodeFrom = value;
    return this;
  }

  InfoLines lintNewCodeFrom(@Nullable String value) {
    lintNewCodeFrom = value;
    return this;
  }

  InfoLines baselineFile(@Nullable String value) {
    baselineFile = value;
    return this;
  }

  InfoLines spotbugsEffort(String value) {
    spotbugsEffort = value;
    return this;
  }

  InfoLines coverage(int instructionPercent, int branchPercent) {
    instruction = instructionPercent;
    branch = branchPercent;
    return this;
  }

  InfoLines packages(int total, int nullMarked, String... notMarked) {
    packages = total;
    marked = nullMarked;
    unmarked = notMarked;
    return this;
  }

  @Override
  public String toString() {
    ObjectNode root = MAPPER.createObjectNode();
    root.put("schemaVersion", 1);
    root.put("sterling", sterling);
    root.put("consoleFormat", 1);
    root.put("project", project);
    root.put("profile", profile);
    if (profileProperty == null) {
      root.putNull("profileProperty");
    } else {
      root.put("profileProperty", profileProperty);
    }
    root.put("attachToCheck", true);
    root.put("daemonJvm", 25);
    ObjectNode toolchain = root.putObject("javaToolchain");
    toolchain.put("active", true);
    toolchain.put("version", 25);
    root.putArray("unsupportedPlugins");
    root.put("projectDir", projectDir);
    root.put("findings", "build/sterling/findings.json");
    ObjectNode format = root.putObject("format");
    format.put("enabled", true);
    format.put("style", style);
    format.put("formatAnnotations", false);
    if (ratchetFrom == null) {
      format.putNull("ratchetFrom");
    } else {
      format.put("ratchetFrom", ratchetFrom);
    }
    ObjectNode formatVersions = format.putObject("versions");
    formatVersions.put("google-java-format", "1.30.0");
    formatVersions.put("spotless", "8.11.0");
    ObjectNode errorProne = root.putObject("errorProne");
    errorProne.put("enabled", true);
    errorProne.put("version", "2.52.0");
    errorProne.put("versionSource", "sterling");
    errorProne.put("warningsAsErrors", false);
    errorProne.put("errorsAsWarnings", false);
    errorProne.put("newCodeFrom", lintNewCodeFrom);
    for (String key : new String[] {"disabledChecks", "warnChecks", "errorChecks", "patchChecks"}) {
      errorProne.putArray(key);
    }
    ObjectNode nullAway = root.putObject("nullAway");
    nullAway.put("enabled", true);
    nullAway.put("active", true);
    nullAway.put("version", "0.14.3");
    nullAway.put("versionSource", "sterling");
    nullAway.put("jspecify", "1.0.0");
    nullAway.put("jspecifySource", "sterling");
    nullAway.put("jspecifyMode", true);
    nullAway.put("requireExplicitNullMarking", false);
    if (packages >= 0) {
      ObjectNode counts = nullAway.putObject("packages");
      counts.put("total", packages);
      counts.put("nullMarked", marked);
      counts.put("nullUnmarked", 0);
      ArrayNode names = counts.putArray("unmarked");
      for (String name : unmarked) {
        names.add(name);
      }
    }
    ObjectNode spotbugs = root.putObject("spotbugs");
    spotbugs.put("enabled", true);
    spotbugs.put("version", "4.9.8");
    spotbugs.put("versionSource", "sterling");
    spotbugs.put("effort", spotbugsEffort);
    spotbugs.put("reportLevel", "MEDIUM");
    spotbugs.putNull("newCodeFrom");
    spotbugs.putNull("excludeFilter");
    if (baselineFile == null) {
      spotbugs.putNull("baselineFile");
    } else {
      spotbugs.put("baselineFile", baselineFile);
    }
    ObjectNode coverage = root.putObject("coverage");
    coverage.put("enabled", true);
    coverage.put("version", "0.8.14");
    coverage.put("versionSource", "sterling");
    coverage.put("instruction", instruction);
    coverage.put("branch", branch);
    if (newCodeFrom == null) {
      coverage.putNull("newCodeFrom");
    } else {
      coverage.put("newCodeFrom", newCodeFrom);
    }
    coverage.putNull("instructionFloor");
    coverage.putArray("excludes");
    coverage.putArray("testTasks");
    coverage.putArray("testedBy");
    coverage.put("excludesMainClass", false);
    coverage.putObject("reports").put("xml", coverageReport);
    return root.toString();
  }
}
