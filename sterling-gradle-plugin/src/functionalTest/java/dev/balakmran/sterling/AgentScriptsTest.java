package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

/** The scripts the agent plugin's skills share, and {@code Detect.java}. */
class AgentScriptsTest extends ScriptTest {
  AgentScriptsTest() {
    super("adopt");
  }

  @Test
  void coverageRoundsTheReportTotalsDown() {
    write(
        "report.xml",
        """
        <?xml version="1.0"?><report name="x"><package name="app">\
        <counter type="INSTRUCTION" missed="1" covered="1"/></package>\
        <counter type="INSTRUCTION" missed="33" covered="67"/>\
        <counter type="BRANCH" missed="7" covered="13"/></report>\
        """);

    Run run = run("Coverage.java", "report.xml");

    assertThat(run.exitCode()).isZero();
    assertThat(run.output().trim()).isEqualTo("{\"instruction\":67,\"branch\":65,\"branches\":20}");
  }

  @Test
  void coverageReportsZeroBranchesForCodeWithoutAny() {
    write(
        "report.xml",
        "<report name=\"x\"><counter type=\"INSTRUCTION\" missed=\"0\" covered=\"5\"/></report>");

    assertThat(run("Coverage.java", "report.xml").output().trim())
        .isEqualTo("{\"instruction\":100,\"branch\":0,\"branches\":0}");
  }

  @Test
  void outcomesRejectsAnythingButItsFixedArguments() {
    javaProject();
    for (String arg :
        List.of("-I", "--init-script=x.gradle", "-Dfoo=bar", "clean", ":a:b c", "--offline")) {
      Run run = run("Outcomes.java", arg);
      assertThat(run.exitCode()).describedAs(arg).isEqualTo(2);
      assertThat(run.output()).describedAs(arg).contains("is not allowed");
    }
    assertThat(dir.resolve("build/sterling-agent/outcomes.json")).doesNotExist();
  }

  @Test
  void outcomesAcceptsEveryCallTheSkillsMake() throws IOException {
    // No ./gradlew here, so a call that passes the allowlist stops at that check instead.
    Pattern call = Pattern.compile("`java scripts/Outcomes\\.java(\\s[^`]*)`");
    List<String> calls = new ArrayList<>();
    try (Stream<Path> files = Files.walk(SKILLS)) {
      for (Path file : files.filter(path -> path.toString().endsWith(".md")).toList()) {
        Matcher matcher = call.matcher(Files.readString(file));
        while (matcher.find()) {
          calls.add(matcher.group(1).trim());
        }
      }
    }

    assertThat(calls).isNotEmpty();
    for (String args : calls) {
      Run run = run("Outcomes.java", args.split("\\s+"));
      assertThat(run.output()).describedAs(args).contains("no ./gradlew here");
    }
  }

  @Test
  @DisabledOnOs(
      value = OS.WINDOWS,
      disabledReason = "Windows runs gradlew.bat, which needs no mode")
  void outcomesStopsWhenTheWrapperIsNotExecutable() {
    javaProject();
    assertThat(dir.resolve("gradlew").toFile().setExecutable(false)).isTrue();

    Run run = run("Outcomes.java", "stlCheck");

    assertThat(run.exitCode()).isEqualTo(2);
    assertThat(run.output()).contains("./gradlew isn't executable");
  }

  @Test
  void outcomesAcceptsStlFix() {
    javaProject();

    Run run = run("Outcomes.java", "stlFix");

    // Without Sterling the task doesn't exist: the run is recorded as failed, not rejected.
    assertThat(run.output()).doesNotContain("is not allowed");
    assertThat(run.exitCode()).isZero();
  }

  @Test
  void outcomesRecordsEachTaskWithTheConfigurationCache() {
    javaProject();
    write("src/main/java/app/App.java", "package app;\n\npublic class App {}\n");

    assertThat(run("Outcomes.java", "compileJava").exitCode()).isZero();
    assertThat(read("build/sterling-agent/outcomes.json"))
        .startsWith("{\"exitCode\":0,")
        .contains("{\"path\":\":compileJava\",\"outcome\":\"SUCCESS\"}");

    run("Outcomes.java", "compileJava");
    assertThat(read("build/sterling-agent/outcomes.json"))
        .contains("{\"path\":\":compileJava\",\"outcome\":\"UP_TO_DATE\"}");

    write("src/main/java/app/App.java", "package app;\n\npublic class App { broken }\n");
    run("Outcomes.java", "compileJava", "--continue");
    assertThat(read("build/sterling-agent/outcomes.json"))
        .startsWith("{\"exitCode\":1,")
        .contains("{\"path\":\":compileJava\",\"outcome\":\"FAILED\"}");
  }

  @Test
  void outcomesWritesOnlyTheMainBuildsFile() {
    javaProject();
    write("settings.gradle.kts", "rootProject.name = \"consumer\"\nincludeBuild(\"lib\")\n");
    write("build.gradle.kts", "plugins { java }\ndependencies { implementation(\"t:lib:1.0\") }\n");
    write("src/main/java/app/App.java", "package app;\n\npublic class App {}\n");
    write("lib/settings.gradle.kts", "rootProject.name = \"lib\"\n");
    write("lib/build.gradle.kts", "plugins { java }\ngroup = \"t\"\nversion = \"1.0\"\n");
    write("lib/src/main/java/lib/Lib.java", "package lib;\n\npublic class Lib {}\n");

    assertThat(run("Outcomes.java", "compileJava").exitCode()).isZero();
    assertThat(read("build/sterling-agent/outcomes.json"))
        .contains("{\"path\":\":compileJava\",\"outcome\":\"SUCCESS\"}");
    assertThat(dir.resolve("lib/build/sterling-agent/outcomes.json")).doesNotExist();
  }

  @Test
  void outcomesKeepsGradlesOutput() {
    javaProject();
    write("src/main/java/app/App.java", "package app;\n\npublic class App {}\n");

    run("Outcomes.java", "compileJava");

    assertThat(read("build/sterling-agent/gradle.log")).contains("compileJava");
  }

  @Test
  void detectStopsOnGradleBelow9WithoutRunningIt() {
    javaProject();
    write(
        "gradle/wrapper/gradle-wrapper.properties",
        "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.14-bin.zip\n");

    Run run = run("Detect.java");

    assertThat(run.exitCode()).isEqualTo(3);
    assertThat(run.output())
        .contains("\"supported\":false")
        .contains("Gradle 8.14: Sterling needs Gradle 9.0 or later");
  }

  @Test
  void detectReadsTheVersionOfACandidateAndANightly() {
    javaProject();
    for (String suffix :
        List.of("rc-1", "milestone-2", "20250401001234+0000", "20250401001234%2B0000")) {
      write(
          "gradle/wrapper/gradle-wrapper.properties",
          "distributionUrl=https\\://services.gradle.org/distributions-snapshots/gradle-8.14-"
              + suffix
              + "-bin.zip\n");

      assertThat(run("Detect.java").output())
          .as(suffix)
          .contains("Gradle 8.14: Sterling needs Gradle 9.0 or later");
    }
  }

  @Test
  void detectReadsWrapperPropertiesWithWindowsLineEndings() {
    javaProject();
    write(
        "gradle/wrapper/gradle-wrapper.properties",
        "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.14-bin.zip\r\n");

    assertThat(run("Detect.java").output())
        .contains("Gradle 8.14: Sterling needs Gradle 9.0 or later");
  }

  @Test
  void detectStopsOnADaemonJdkBelow21() {
    javaProject();
    write("gradle/gradle-daemon-jvm.properties", "toolchainVersion=17\n");

    Run run = run("Detect.java");

    assertThat(run.exitCode()).isEqualTo(3);
    assertThat(run.output()).contains("Gradle runs on JDK 17 (gradle-daemon-jvm.properties)");
  }

  @Test
  void detectStopsOnAToolchainBelow21AfterAskingGradle() {
    javaProject();
    write(
        "build.gradle.kts",
        "plugins { java }\n\njava { toolchain { languageVersion = JavaLanguageVersion.of(17) } }\n");

    Run run = run("Detect.java");

    assertThat(run.exitCode()).isEqualTo(3);
    assertThat(run.output()).contains("Java toolchain below 21 in: : (17)");
  }

  // A control character in Gradle's output, such as a bell or an ANSI escape, must still give JSON.
  @Test
  void detectStopsWithValidJsonWhenTheBuildFailsWithAControlCharacter() {
    javaProject();
    write(
        "build.gradle.kts",
        "plugins { java }\n\nthrow GradleException(\"bad\\u0007build\\u001b\")\n");

    Run run = run("Detect.java");

    assertThat(run.exitCode()).isEqualTo(3);
    assertThat(run.output()).contains("The build failed while detecting").contains("\\u0007");
  }

  @Test
  void detectDescribesToolsDependenciesSourcesAndGit() {
    javaProject();
    write(
        "build.gradle.kts",
        """
        plugins {
            java
            jacoco
            checkstyle
        }

        java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

        sourceSets { main { java { srcDir("build/generated/sources/openapi") } } }

        dependencies {
            compileOnly("org.projectlombok:lombok:1.18.48")
            annotationProcessor("org.mapstruct:mapstruct-processor:1.6.3")
        }

        tasks.jacocoTestCoverageVerification {
            violationRules { rule { limit { minimum = "0.5".toBigDecimal() } } }
        }
        """);
    write("src/main/java/app/package-info.java", "@NullMarked\npackage app;\n");
    write("src/main/java/app/App.java", "package app;\n\npublic class App {\n    int x;\n}\n");
    write(".pre-commit-config.yaml", "repos: []\n");
    write("build-logic/settings.gradle.kts", "");
    git("init", "-q", "-b", "main");
    git("add", ".");
    git("-c", "user.name=t", "-c", "user.email=t@example.com", "commit", "-q", "-m", "init");

    Run run = run("Detect.java");

    assertThat(run.exitCode()).isZero();
    assertThat(run.output())
        .contains("\"supported\":true")
        .contains("\"git\":{\"repository\":true,\"clean\":true,\"branch\":\"main\"")
        .contains("\"hookManager\":\"pre-commit\"")
        .contains("\"buildLogic\":\"build-logic\",\"sterlingVersion\":null")
        .contains("\"plugins\":[\"java\",\"jacoco\",\"checkstyle\"]")
        .contains("\"lombok\":\"1.18.48\"")
        .contains("\"mapstruct\":\"1.6.3\"")
        .contains("\"toolchain\":21")
        .contains("\"generatedSourceDirs\":[\"build/generated/sources/openapi\"]")
        .contains("\"javaSources\":2,\"nullMarkedPackages\":1,\"fourSpaceIndentShare\":100")
        .contains("\"jacocoRules\":[\"INSTRUCTION:COVEREDRATIO:0.5\"]");
  }

  @Test
  void detectIgnoresACatalogVersionNoProjectApplies() {
    javaProject();
    write("gradle/libs.versions.toml", "[versions]\nsterling = \"0.7.0\"\n");

    Run run = run("Detect.java");

    assertThat(run.exitCode()).isZero();
    assertThat(run.output())
        .contains("\"versionCatalog\":true")
        .contains("\"sterlingVersion\":null");
  }

  private void git(String... args) {
    List<String> command = new ArrayList<>(List.of("git"));
    command.addAll(List.of(args));
    try {
      Process process = new ProcessBuilder(command).directory(dir.toFile()).inheritIO().start();
      assertThat(process.waitFor()).describedAs("git " + String.join(" ", args)).isZero();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
