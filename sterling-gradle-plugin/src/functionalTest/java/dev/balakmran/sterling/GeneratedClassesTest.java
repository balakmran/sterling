package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Classes compiled from generated sources: an OpenAPI-style source directory under {@code
 * build/generated} and a MapStruct mapper's implementation, listed once and left out by SpotBugs.
 */
class GeneratedClassesTest {
  private static final String MAPSTRUCT = "1.6.3";

  @TempDir Path dir;

  private Fixture fixture(String extra) {
    return new Fixture(dir)
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }

            repositories { mavenCentral() }

            dependencies {
                implementation("org.mapstruct:mapstruct:%s")
                annotationProcessor("org.mapstruct:mapstruct-processor:%s")
            }

            sourceSets { main { java.srcDir("build/generated/sources/openapi/java/main") } }

            testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }

            """
                    .formatted(MAPSTRUCT, MAPSTRUCT)
                + extra)
        .file(
            "build/generated/sources/openapi/java/main/gen/api/OrderDto.java",
            """
            package gen.api;

            public class OrderDto {
              private String id;

              public String getId() {
                return id;
              }

              public void setId(String id) {
                this.id = id;
              }

              public static class Builder {
                public OrderDto build() {
                  return new OrderDto();
                }
              }
            }
            """)
        .file("src/main/java/app/Order.java", "package app;\n\npublic record Order(String id) {}\n")
        .file(
            "src/main/java/app/OrderView.java",
            "package app;\n\npublic record OrderView(String id) {}\n")
        .file(
            "src/main/java/app/OrderMapper.java",
            """
            package app;

            import org.mapstruct.Mapper;

            @Mapper
            public interface OrderMapper {
              OrderView toView(Order order);
            }
            """);
  }

  @Test
  void listsGeneratedClassesAndSpotbugsSkipsThem() {
    Fixture fixture = fixture("");

    BuildResult result = fixture.build("stlSpotbugsFilter");

    assertThat(outcome(result, ":stlGeneratedClasses")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("build/sterling/generated-classes.txt"))
        .isEqualTo("app.OrderMapperImpl\ngen.api.OrderDto\n");
    // The same <Match> elements stlSpotbugsFilter wrote when it scanned the directories itself.
    assertThat(fixture.read("build/sterling/spotbugs-exclude.xml"))
        .contains(
            """
              <Match>
                <Class name="~app\\.OrderMapperImpl(\\$.*)?"/>
              </Match>
              <Match>
                <Class name="~gen\\.api\\.OrderDto(\\$.*)?"/>
              </Match>
            </FindBugsFilter>\
            """);
  }

  // Covers every hand-written class; the generated ones stay untested.
  private static final String TESTS =
      """
      package app;

      import static org.junit.jupiter.api.Assertions.assertEquals;

      import org.junit.jupiter.api.Test;

      class OrderTest {
        @Test
        void records() {
          assertEquals("1", new Order("1").id());
          assertEquals("1", new OrderView("1").id());
        }
      }
      """;

  @Test
  void coverageLeavesOutGeneratedClasses() {
    Fixture fixture = fixture("").file("src/test/java/app/OrderTest.java", TESTS);

    BuildResult result = fixture.build("stlCov", "jacocoTestReport");

    assertThat(outcome(result, ":jacocoTestCoverageVerification"))
        .describedAs(result.getOutput())
        .isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("build/sterling/generated-classes.txt"))
        .isEqualTo("app.OrderMapperImpl\ngen.api.OrderDto\n");
    assertThat(fixture.read("build/reports/jacoco/test/jacocoTestReport.xml"))
        .contains("app/Order\"")
        .doesNotContain("OrderMapperImpl")
        .doesNotContain("OrderDto");
  }

  @Test
  void coverageReusesTheConfigurationCacheAndStaysUpToDate() {
    Fixture fixture = fixture("").file("src/test/java/app/OrderTest.java", TESTS);
    fixture.build("stlCov");

    BuildResult second = fixture.build("stlCov");

    assertThat(second.getOutput()).contains("Reusing configuration cache.");
    assertThat(outcome(second, ":jacocoTestCoverageVerification"))
        .isEqualTo(TaskOutcome.UP_TO_DATE);
  }

  @Test
  void theListIsUpToDateUntilTheGeneratedSourcesChange() {
    Fixture fixture = fixture("");
    fixture.build("stlGeneratedClasses");

    assertThat(outcome(fixture.build("stlGeneratedClasses"), ":stlGeneratedClasses"))
        .isEqualTo(TaskOutcome.UP_TO_DATE);

    fixture.file(
        "build/generated/sources/openapi/java/main/gen/api/CustomerDto.java",
        "package gen.api;\n\npublic class CustomerDto {}\n");
    BuildResult changed = fixture.build("stlGeneratedClasses");

    assertThat(outcome(changed, ":stlGeneratedClasses")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(fixture.read("build/sterling/generated-classes.txt"))
        .contains("gen.api.CustomerDto");
  }

  // Badly formatted, with an Error Prone error and a SpotBugs finding, and no test covers it.
  private static final String BAD =
      """
      package %s;

      public class Bad {
          public int length() {
              new IllegalStateException("never thrown");
              String text = null;
              return text.length();
          }
      }
      """;

  @Test
  void theGatePassesWithBadCodeWhereGeneratorsWriteByDefault() {
    Fixture fixture =
        fixture("")
            .file("src/test/java/app/OrderTest.java", TESTS)
            // OpenAPI Generator's default, then jOOQ's.
            .file(
                "build/generate-resources/main/src/main/java/openapi/Bad.java",
                BAD.formatted("openapi"))
            .file("build/generated-src/jooq/main/jooq/Bad.java", BAD.formatted("jooq"));
    fixture.file(
        "build.gradle.kts",
        fixture.read("build.gradle.kts")
            + """
            sourceSets {
                main {
                    java.srcDir("build/generate-resources/main/src/main/java")
                    java.srcDir("build/generated-src/jooq/main")
                }
            }
            """);

    BuildResult result = fixture.build("stlCheck");

    for (String task :
        List.of(
            ":spotlessJavaCheck",
            ":compileJava",
            ":spotbugsMain",
            ":jacocoTestCoverageVerification",
            ":stlCheck")) {
      assertThat(outcome(result, task)).describedAs(task).isEqualTo(TaskOutcome.SUCCESS);
    }
    assertThat(fixture.read("build/sterling/generated-classes.txt"))
        .isEqualTo("app.OrderMapperImpl\ngen.api.OrderDto\njooq.Bad\nopenapi.Bad\n");
    assertThat(fixture.read("build/reports/jacoco/test/jacocoTestReport.xml"))
        .contains("app/Order\"")
        .doesNotContain("Bad");
  }

  // AutoValue names a class $AutoValue_Foo when an extension adds one on top of it.
  @Test
  void theGatePassesWithBadGeneratedClassesNamedWithADollarSign() {
    Fixture fixture =
        fixture("")
            .file("src/test/java/app/OrderTest.java", TESTS)
            .file(
                "build/generated/sources/openapi/java/main/gen/api/$AutoValue_Bad.java",
                """
                package gen.api;

                public class $AutoValue_Bad {
                  public int length() {
                    String text = null;
                    return text.length();
                  }

                  public static class Nested {
                    public int length() {
                      String text = null;
                      return text.length();
                    }
                  }
                }
                """);

    BuildResult result = fixture.build("stlCheck", "jacocoTestReport");

    for (String task : List.of(":spotbugsMain", ":jacocoTestCoverageVerification", ":stlCheck")) {
      assertThat(outcome(result, task)).describedAs(task).isEqualTo(TaskOutcome.SUCCESS);
    }
    assertThat(fixture.read("build/sterling/generated-classes.txt"))
        .contains("gen.api.$AutoValue_Bad\n");
    assertThat(fixture.read("build/reports/jacoco/test/jacocoTestReport.xml"))
        .contains("app/Order\"")
        .doesNotContain("AutoValue_Bad");
  }

  // A layout that keeps modules' directories clean, a plain rename, a path with a space, and one
  // outside the root project.
  @ParameterizedTest
  @ValueSource(strings = {"build/core", "core/out", "all output/core", "../elsewhere/core"})
  void theGatePassesWithBadGeneratedCodeInAMovedBuildDirectory(String build) {
    String bad =
        """
        package gen;

        public class Bad {
            public int length() {
                new IllegalStateException("never thrown");
                Integer removed = new Integer(1);
                String text = null;
                return text.length() + removed;
            }
        }
        """;
    Fixture fixture =
        new Fixture(dir.resolve("project"))
            .file("settings.gradle.kts", "rootProject.name = \"consumer\"\ninclude(\"core\")\n")
            // The directory moves after Sterling is applied and configured.
            .file(
                "core/build.gradle.kts",
                """
                plugins {
                    java
                    id("dev.balakmran.sterling")
                }

                repositories { mavenCentral() }

                testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }

                sourceSets { main { java.srcDir(layout.buildDirectory.dir("generated/openapi")) } }

                layout.buildDirectory = rootDir.resolve("%s")
                """
                    .formatted(build))
            .file(
                "core/src/main/java/app/package-info.java",
                "@org.jspecify.annotations.NullMarked\npackage app;\n")
            .file(
                "core/src/main/java/app/Order.java",
                "package app;\n\npublic record Order(String id) {}\n")
            .file(
                "core/src/test/java/app/OrderTest.java",
                """
                package app;

                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.Test;

                class OrderTest {
                  @Test
                  void id() {
                    assertEquals("1", new Order("1").id());
                  }
                }
                """)
            .file(build + "/generated/openapi/gen/Bad.java", bad);

    BuildResult result = fixture.build("stlCheck", "jacocoTestReport", "stlInfo");

    for (String task :
        List.of(
            ":core:spotlessJavaCheck",
            ":core:compileJava",
            ":core:spotbugsMain",
            ":core:jacocoTestCoverageVerification",
            ":core:stlCheck")) {
      assertThat(outcome(result, task)).describedAs(task).isEqualTo(TaskOutcome.SUCCESS);
    }
    assertThat(fixture.read(build + "/sterling/generated-classes.txt")).isEqualTo("gen.Bad\n");
    assertThat(fixture.read(build + "/sterling/findings.json")).doesNotContain("Bad.java");
    assertThat(fixture.read(build + "/reports/jacoco/test/jacocoTestReport.xml"))
        .contains("app/Order\"")
        .doesNotContain("Bad");
    assertThat(result.getOutput()).contains("1 of 1 main packages @NullMarked");

    fixture.build("stlFmt");
    assertThat(fixture.read(build + "/generated/openapi/gen/Bad.java")).isEqualTo(bad);
    assertThat(fixture.build("stlCheck", "jacocoTestReport", "stlInfo").getOutput())
        .contains("Reusing configuration cache.");
  }
}
