package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The {@code sterling.newCodeFrom} Gradle property, which sets the reference for every tool. */
class NewCodePropertyTest {
  private static final String ALL = "-Psterling.newCodeFrom=all";

  @TempDir Path dir;

  private Fixture fixture(String settings) {
    return new Fixture(dir)
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }

            repositories { mavenCentral() }

            """
                + settings);
  }

  // The references of Error Prone, SpotBugs and coverage, as stlInfo --json has them.
  private static String references(String json) {
    return String.join(
        " ",
        Pattern.compile("\"newCodeFrom\":(null|\"[^\"]*\")")
            .matcher(json)
            .results()
            .map(match -> match.group(1).replace("\"", ""))
            .toList());
  }

  private static String references(Fixture fixture, String... properties) {
    String[] args =
        Stream.concat(Stream.of("-q", "stlInfo", "--json"), Stream.of(properties))
            .toArray(String[]::new);
    return references(fixture.build(args).getOutput());
  }

  @Test
  void itSetsEveryToolAndCoveragesOwnPropertyAndTheScriptComeFirst() {
    Fixture fixture = fixture("");

    assertThat(references(fixture)).isEqualTo("null null null");
    assertThat(references(fixture, ALL)).isEqualTo("all all all");
    assertThat(references(fixture, ALL, "-Psterling.coverage.newCodeFrom=own"))
        .isEqualTo("all all own");

    fixture("sterling { errorProne { newCodeFrom = \"script\" } }\n");
    assertThat(references(fixture, ALL)).isEqualTo("script all all");

    fixture("sterling { spotbugs { newCodeFrom.convention(null) } }\n");
    assertThat(references(fixture, ALL)).isEqualTo("all null all");
  }

  @Test
  void theWholeGatePassesOldFindingsAndFailsOnEachToolsNewOne() {
    try (GitRepo repo = new GitRepo(dir)) {
      Fixture fixture = fixture("sterling { coverage { enabled = false } }\n");
      repo.write(".gitignore", "build/\n.gradle/\n.sterling-toolchain.init.gradle\n")
          .write("src/main/java/app/Old.java", findings("Old"))
          .commitAll("base")
          .branch("feature");
      fixture.build("stlCheck", "-Psterling.newCodeFrom=main");

      fixture.file("src/main/java/app/New.java", findings("New"));
      String output =
          fixture.buildAndFail("stlCheck", "--continue", "-Psterling.newCodeFrom=main").getOutput();

      assertThat(output)
          .contains("app/New.java:5 [ErrorProne:SelfAssignment] ")
          .contains("app/New.java:10 [SpotBugs:NP_ALWAYS_NULL] ")
          .doesNotContain("app/Old.java:5 [ErrorProne", "app/Old.java:10 [SpotBugs");
      assertThat(fixture.read("build/sterling/findings.json"))
          .containsPattern("SelfAssignment\",\"severity\":\"error\"[^}]*New.java")
          .containsPattern("SelfAssignment\",\"severity\":\"warning\"[^}]*Old.java")
          .containsPattern("NP_ALWAYS_NULL\",\"severity\":\"error\"[^}]*New.java")
          .containsPattern("NP_ALWAYS_NULL\",\"severity\":\"warning\"[^}]*Old.java");
    }
  }

  // Formatted, with one Error Prone error and one SpotBugs finding.
  private static String findings(String name) {
    return "package app;\n\npublic class "
        + name
        + " {\n  public void set(int y) {\n    y = y;\n  }\n\n  public int length() {\n"
        + "    String text = null;\n    return text.length();\n  }\n}\n";
  }

  @Test
  void anEmptyValueFailsAndNamesTheProperty() {
    assertThat(fixture("").buildAndFail("stlCheck", "-Psterling.newCodeFrom=").getOutput())
        .contains("sterling.newCodeFrom must not be empty. Leave it unset to turn it off.");
  }
}
