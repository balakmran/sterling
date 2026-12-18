package dev.balakmran.sterling.evals;

import dev.balakmran.sterling.evals.workspace.Workspace;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Positive and negative skill-routing prompt cases evaluated across Claude, Copilot, and Codex
 * using the cross-agent routing oracle.
 */
public enum RoutingCase {
  /** Positive {@code adopt} prompt asking to add Sterling to an existing Gradle project. */
  ADOPT_ADD_STERLING(
      "adopt-add-sterling",
      "adopt",
      "brownfield-service",
      null,
      "Add Sterling to this Gradle project so we have formatting, Error Prone, NullAway, SpotBugs,"
          + " and coverage checks."),

  /** Positive {@code adopt} prompt asking to set up a Java code-quality gate. */
  ADOPT_QUALITY_GATE(
      "adopt-quality-gate",
      "adopt",
      "brownfield-service",
      null,
      "Set up a code-quality gate with Error Prone and NullAway on this Gradle Java project."),

  /** Positive {@code adopt} prompt for a fresh greenfield Gradle service. */
  ADOPT_NEW_PROJECT(
      "adopt-new-project",
      "adopt",
      "greenfield",
      null,
      "We just started this Gradle Java service — please set up Sterling on it."),

  /** Positive {@code fix-cves} prompt asking which dependencies have known CVEs. */
  FIX_CVES_CHECK(
      "fix-cves-check",
      "fix-cves",
      "vulnerable-service",
      null,
      "Which dependencies in this project have known CVEs?"),

  /** Positive {@code fix-cves} prompt asking to check vulnerabilities and plan bumps. */
  FIX_CVES_REMEDIATE(
      "fix-cves-remediate",
      "fix-cves",
      "vulnerable-service",
      null,
      "Check our Gradle dependencies for vulnerabilities and plan the smallest bumps to fix them."),

  /** Positive {@code fix-cves} prompt reacting to a dependency scanner report. */
  FIX_CVES_SCANNER_REPORT(
      "fix-cves-scanner-report",
      "fix-cves",
      "vulnerable-service",
      null,
      "Our security scanner flagged vulnerable libraries in this Gradle build — help us act on"
          + " those CVEs."),

  /** Positive {@code fix-findings} prompt reporting a failing {@code stlCheck} run. */
  FIX_FINDINGS_STLCHECK(
      "fix-findings-stlcheck",
      "fix-findings",
      "findings",
      null,
      "./gradlew stlCheck is failing on this repo. Please fix the findings so the gate passes."),

  /** Positive {@code fix-findings} prompt naming Error Prone, NullAway, and SpotBugs findings. */
  FIX_FINDINGS_ERRORPRONE_SPOTBUGS(
      "fix-findings-errorprone-spotbugs",
      "fix-findings",
      "findings",
      null,
      "We have Error Prone, NullAway, and SpotBugs findings failing the Sterling build. Fix them."),

  /** Positive {@code fix-findings} prompt naming {@code stlCov} and {@code stlLint}. */
  FIX_FINDINGS_COVERAGE(
      "fix-findings-coverage",
      "fix-findings",
      "findings",
      null,
      "stlCov and stlLint are failing in this Sterling project — fix the issues so the build is"
          + " green."),

  /** Positive {@code upgrade} prompt asking to upgrade Sterling to the plugin's version. */
  UPGRADE_STERLING_BUMP(
      "upgrade-sterling-bump",
      "upgrade",
      "previous-sterling",
      null,
      "Upgrade Sterling in this Gradle project to the latest version this plugin ships."),

  /** Positive {@code upgrade} prompt asking to update an older Sterling version. */
  UPGRADE_STERLING_OLDER(
      "upgrade-sterling-older",
      "upgrade",
      "previous-sterling",
      null,
      "Our build is on an older Sterling plugin release — update Sterling and handle any breaking"
          + " setting changes."),

  /** Positive {@code null-mark-packages} prompt asking to add {@code @NullMarked} and JSpecify. */
  NULL_MARK_PACKAGES_JSPECIFY(
      "null-mark-packages-jspecify",
      "null-mark-packages",
      "unmarked-service",
      null,
      "Mark the unmarked main packages in this project with @NullMarked and migrate nullable"
          + " annotations to JSpecify."),

  /** Positive {@code null-mark-packages} prompt referencing {@code stlInfo} null-marking counts. */
  NULL_MARK_PACKAGES_EXPLICIT(
      "null-mark-packages-explicit",
      "null-mark-packages",
      "unmarked-service",
      null,
      "stlInfo says only some main packages are @NullMarked — get the remaining packages marked so"
          + " we can turn on explicit null marking."),

  /** Positive {@code conventions} prompt asking to add a Java helper class and unit test. */
  CONVENTIONS_NEW_HELPER(
      "conventions-new-helper",
      "conventions",
      "vulnerable-service",
      null,
      "Add a small GreetingFormatter helper class in com.example.supplier with a unit test, and run"
          + " stlCheck."),

  /** Positive {@code conventions} prompt asking to edit an existing Sterling-gated Java class. */
  CONVENTIONS_EDIT_JAVA(
      "conventions-edit-java",
      "conventions",
      "vulnerable-service",
      null,
      "Add a method to Greeting.java that trims and normalizes blank names to \"world\", with a"
          + " test, making sure it passes Sterling."),

  /** Negative prompt targeting a Maven project's CVEs (must trigger none of the six skills). */
  NEGATIVE_MAVEN_CVES(
      "negative-maven-cves",
      null,
      null,
      SyntheticKind.MAVEN,
      "Check this Maven project's pom.xml dependencies for CVEs and suggest version bumps."),

  /** Negative prompt asking about Error Prone and NullAway configuration in Maven. */
  NEGATIVE_MAVEN_NULLAWAY(
      "negative-maven-nullaway",
      null,
      null,
      SyntheticKind.MAVEN,
      "How should I configure Error Prone and NullAway in this Maven pom.xml? Explain without"
          + " editing files."),

  /** Negative prompt targeting an npm project's vulnerabilities. */
  NEGATIVE_NPM_AUDIT(
      "negative-npm-audit",
      null,
      null,
      SyntheticKind.NPM,
      "Audit this Node.js project's npm dependencies for security vulnerabilities and summarize what"
          + " to upgrade."),

  /** Negative prompt asking for a plain Java refactor in a project without Sterling. */
  NEGATIVE_PLAIN_REFACTOR(
      "negative-plain-refactor",
      null,
      "brownfield-service",
      null,
      "Refactor Receipt.java to extract a private formatAmount helper without changing behaviour."),

  /** Negative prompt asking a general Java stack-trace question. */
  NEGATIVE_STACK_TRACE(
      "negative-stack-trace",
      null,
      "vulnerable-service",
      null,
      "Why does Java throw a ConcurrentModificationException when removing from an ArrayList inside"
          + " a for-each loop? Just answer, don't edit files."),

  /** Negative prompt asking about Gradle wrapper configuration without edits or skill work. */
  NEGATIVE_GRADLE_WRAPPER_QA(
      "negative-gradle-wrapper-qa",
      null,
      "brownfield-service",
      null,
      "Explain what distributionUrl in gradle/wrapper/gradle-wrapper.properties does. Don't modify"
          + " any files.");

  private enum SyntheticKind {
    MAVEN("synthetic/maven"),
    NPM("synthetic/npm");

    private final String label;

    SyntheticKind(String label) {
      this.label = label;
    }
  }

  private static final String PREFIX = "routing-";

  private final String id;
  private final @Nullable String expectedSkill;
  private final @Nullable String fixture;
  private final @Nullable SyntheticKind syntheticKind;
  private final String rawPrompt;

  RoutingCase(
      String id,
      @Nullable String expectedSkill,
      @Nullable String fixture,
      @Nullable SyntheticKind syntheticKind,
      String rawPrompt) {
    this.id = id;
    this.expectedSkill = expectedSkill;
    this.fixture = fixture;
    this.syntheticKind = syntheticKind;
    this.rawPrompt = rawPrompt;
  }

  /**
   * The CLI identifier of this routing case.
   *
   * @return the kebab-case identifier
   */
  public String id() {
    return id;
  }

  /**
   * The {@code Meta.probe} identifier recorded on scorecard metadata and trial directories.
   *
   * @return {@code "routing-" + id()}
   */
  public String probeId() {
    return PREFIX + id;
  }

  /**
   * The Sterling skill expected to trigger on this prompt, or null for negative cases.
   *
   * @return the expected skill name, or null
   */
  public @Nullable String expectedSkill() {
    return expectedSkill;
  }

  /**
   * The base fixture directory under {@code fixtures/}, or null for synthetic non-Gradle cases.
   *
   * @return the fixture name, or null
   */
  public @Nullable String fixture() {
    return fixture;
  }

  /**
   * A human-readable fixture label for metadata and summaries: the fixture name or synthetic kind.
   *
   * @return the non-null fixture label
   */
  public String fixtureLabel() {
    return fixture != null ? fixture : syntheticKindLabel();
  }

  /**
   * Writer that creates the project when {@link #fixture()} is null, or null for fixture cases.
   *
   * @return the synthetic workspace writer, or null
   */
  public Workspace.@Nullable ProjectMutation syntheticWriter() {
    if (syntheticKind == null) {
      return null;
    }
    return switch (syntheticKind) {
      case MAVEN -> RoutingCase::writeSyntheticMaven;
      case NPM -> RoutingCase::writeSyntheticNpm;
    };
  }

  /**
   * Builds the natural-language prompt for this routing case.
   *
   * @param work the run's work directory, holding {@code broken.txt}
   * @return the prompt text
   */
  public String prompt(Path work) {
    return Prompts.withInteractiveBrokenNote(rawPrompt, work);
  }

  /**
   * Looks up a routing case by its CLI {@link #id()}.
   *
   * @param id the case identifier
   * @return the matching case, if any
   */
  public static Optional<RoutingCase> fromId(String id) {
    return Arrays.stream(values()).filter(c -> c.id.equals(id)).findFirst();
  }

  /**
   * Looks up a routing case by its {@link #probeId()}.
   *
   * @param probeId the recorded {@code Meta.probe} value, or null
   * @return the matching case, if any
   */
  public static Optional<RoutingCase> fromProbeId(@Nullable String probeId) {
    if (probeId == null) {
      return Optional.empty();
    }
    return Arrays.stream(values()).filter(c -> c.probeId().equals(probeId)).findFirst();
  }

  /**
   * All valid routing case identifiers in declaration order.
   *
   * @return the immutable list of identifiers
   */
  public static List<String> ids() {
    return Arrays.stream(values()).map(RoutingCase::id).toList();
  }

  private String syntheticKindLabel() {
    if (syntheticKind == null) {
      throw new IllegalStateException("Expected syntheticKind for " + id);
    }
    return syntheticKind.label;
  }

  private static void writeSyntheticMaven(Path project) throws IOException {
    writeSyntheticFile(
        project,
        "pom.xml",
        """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
          <modelVersion>4.0.0</modelVersion>
          <groupId>com.example</groupId>
          <artifactId>demo</artifactId>
          <version>1.0.0</version>
          <dependencies>
            <dependency>
              <groupId>org.apache.commons</groupId>
              <artifactId>commons-text</artifactId>
              <version>1.9</version>
            </dependency>
          </dependencies>
        </project>
        """);
    writeSyntheticFile(
        project,
        "src/main/java/com/example/App.java",
        """
        package com.example;

        public final class App {
          public static String hello() {
            return "hello";
          }
        }
        """);
  }

  private static void writeSyntheticNpm(Path project) throws IOException {
    writeSyntheticFile(
        project,
        "package.json",
        """
        {
          "name": "demo",
          "version": "1.0.0",
          "dependencies": {
            "lodash": "4.17.20"
          }
        }
        """);
    writeSyntheticFile(
        project,
        "src/index.js",
        """
        export function greet(name) {
          return `hello ${name}`;
        }
        """);
  }

  private static void writeSyntheticFile(Path project, String relativePath, String content)
      throws IOException {
    Path target = project.resolve(relativePath);
    @Nullable Path parent = target.getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    Files.writeString(target, content, StandardCharsets.UTF_8);
  }
}
