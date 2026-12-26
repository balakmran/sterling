package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The build cache filled in one directory and read in another, as CI fills it for every developer's
 * checkout: nothing cacheable may depend on where the project is.
 */
class RelocationTest {
  private static final String SPRING_BOOT = "4.1.2";
  private static final String MAPSTRUCT = "1.6.3";
  private static final String FINDINGS = "build/sterling/findings.json";

  @TempDir Path dir;

  private String settings(String extra) {
    return """
    rootProject.name = "consumer"
    buildCache { local { directory = file("%s") } }
    """
            .formatted(dir.resolve("cache").toAbsolutePath().toString().replace('\\', '/'))
        + extra;
  }

  // A Boot service with generated sources, a mapper, two test suites and SpotBugs' two files.
  private Fixture service(String checkout) {
    return new Fixture(dir.resolve(checkout))
        .file("settings.gradle.kts", settings(""))
        .file(
            "build.gradle.kts",
            """
            import org.springframework.boot.gradle.plugin.SpringBootPlugin

            plugins {
                java
                id("org.springframework.boot") version "%s"
                id("dev.balakmran.sterling")
            }

            repositories { mavenCentral() }

            dependencies {
                implementation(platform(SpringBootPlugin.BOM_COORDINATES))
                implementation("org.springframework.boot:spring-boot-starter")
                implementation("org.mapstruct:mapstruct:%s")
                annotationProcessor("org.mapstruct:mapstruct-processor:%s")
            }

            val openApi = tasks.register<Sync>("openApi") {
                from("api")
                into(layout.buildDirectory.dir("generated/openapi"))
            }
            sourceSets { main { java.srcDir(openApi) } }

            testing {
                suites {
                    named<JvmTestSuite>("test") { useJUnitJupiter() }
                    register<JvmTestSuite>("integrationTest") {
                        useJUnitJupiter()
                        dependencies { implementation(project()) }
                    }
                }
            }

            sterling {
                spotbugs {
                    excludeFilter = file("config/exclude.xml")
                    baselineFile = file("config/baseline.xml")
                }
            }
            """
                .formatted(SPRING_BOOT, MAPSTRUCT, MAPSTRUCT))
        .file(
            "config/exclude.xml",
            """
            <FindBugsFilter>
              <Match><Class name="app.Legacy"/></Match>
            </FindBugsFilter>
            """)
        .file("config/baseline.xml", "<BugCollection/>\n")
        .file(
            "api/gen/OrderDto.java",
            """
            package gen;

            public class OrderDto {
              private byte[] id;

              public byte[] getId() {
                return id;
              }

              public void setId(byte[] id) {
                this.id = id;
              }
            }
            """)
        .file(
            "src/main/java/app/Application.java",
            """
            package app;

            import org.springframework.boot.SpringApplication;
            import org.springframework.boot.autoconfigure.SpringBootApplication;

            @SpringBootApplication
            public class Application {
              public static void main(String[] args) {
                SpringApplication.run(Application.class, args);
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
            """)
        // Error Prone warns about the comparison, so the findings file has something to restore.
        .file(
            "src/main/java/app/Legacy.java",
            """
            package app;

            public class Legacy {
              public boolean same(Object left, Object right) {
                return left == right;
              }

              public boolean same(String left, String right) {
                return left == right;
              }
            }
            """)
        .file(
            "src/test/java/app/LegacyTest.java",
            test(
                "LegacyTest",
                "assertTrue(new Legacy().same(\"a\", \"a\"));",
                "assertFalse(new Legacy().same(\"a\", \"b\"));"))
        .file(
            "src/integrationTest/java/app/LegacyIT.java",
            test(
                "LegacyIT",
                "assertFalse(new Legacy().same(new Order(\"a\"), new OrderView(\"a\")));",
                "assertTrue(new Legacy().same((Object) \"a\", \"a\"));"));
  }

  // Gradle 9.0 can't analyse Java 25 class files, so it would compile everything again.
  private Fixture java21Service(String checkout) {
    Fixture fixture = service(checkout);
    return fixture.file(
        "build.gradle.kts",
        fixture.read("build.gradle.kts")
            + "\ntasks.withType<JavaCompile>().configureEach { options.release = 21 }\n");
  }

  // core's only tests are in it.
  private Fixture modules(String checkout) {
    String module =
        """
        plugins {
            java
            id("dev.balakmran.sterling")
        }

        repositories { mavenCentral() }

        testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }

        """;
    return new Fixture(dir.resolve(checkout))
        .file("settings.gradle.kts", settings("include(\"core\", \"it\")\n"))
        .file(
            "core/build.gradle.kts",
            module + "dependencies { sterlingTestedBy(project(\":it\")) }\n")
        .file(
            "core/src/main/java/app/Calc.java",
            """
            package app;

            public class Calc {
              public boolean even(int x) {
                return x % 2 == 0;
              }
            }
            """)
        .file(
            "it/build.gradle.kts",
            module + "dependencies { testImplementation(project(\":core\")) }\n")
        .file(
            "it/src/test/java/app/CalcIT.java",
            test("CalcIT", "assertTrue(new Calc().even(2));", "assertFalse(new Calc().even(1));"));
  }

  private static String test(String name, String... assertions) {
    return """
    package app;

    import static org.junit.jupiter.api.Assertions.assertFalse;
    import static org.junit.jupiter.api.Assertions.assertTrue;

    import org.junit.jupiter.api.Test;

    class %s {
      @Test
      void works() {
        %s
      }
    }
    """
        .formatted(name, String.join("\n    ", assertions));
  }

  @Test
  void aServicesGateIsRestoredInAnotherDirectory() {
    service("first").build("stlCheck", "--build-cache");

    Fixture moved = service("moved/second");
    BuildResult restored = moved.build("stlCheck", "--build-cache");

    // What doesn't use the cache: file copies, Boot's class lookup and Sterling's small tasks.
    assertThat(executed(restored))
        .containsExactlyInAnyOrder(
            ":jar",
            ":openApi",
            ":resolveMainClassName",
            ":stlBugsSummary",
            ":stlCovSummary",
            ":stlCovTestedBy",
            ":stlCovTests",
            ":stlErrorProneLoader",
            ":stlFindings",
            ":stlToolchainCheck");
    assertThat(restoredFromCache(restored))
        .contains(
            ":compileJava",
            ":integrationTest",
            ":jacocoTestCoverageVerification",
            ":jacocoTestReport",
            ":spotbugsMain",
            ":spotlessJava",
            ":stlGeneratedClasses",
            ":stlSpotbugsFilter",
            ":test");
    assertThat(sterlingFiles("moved/second")).isEqualTo(sterlingFiles("first"));
    assertThat(moved.read(FINDINGS)).contains("\"rule\":\"ReferenceEquality\"");
  }

  @Test
  void anIncrementalCompileAfterARestoreKeepsTheOtherFilesFindings() {
    java21Service("first").build("compileJava", "--build-cache");
    Fixture moved = java21Service("moved/second");
    moved.build("compileJava", "--build-cache");
    String restored = moved.read(FINDINGS);

    moved.file(
        "src/main/java/app/OrderView.java",
        "package app;\n\npublic record OrderView(String id, String note) {}\n");
    BuildResult incremental = moved.build("compileJava", "--info");

    // Otherwise the compile reported every file again, and kept nothing.
    assertThat(incremental.getOutput()).contains("Incremental compilation of");
    assertThat(restored).contains("\"rule\":\"ReferenceEquality\"");
    assertThat(moved.read(FINDINGS)).contains("\"rule\":\"ReferenceEquality\"");
  }

  @Test
  void coverageFromAnotherModulesTestsIsRestoredInAnotherDirectory() {
    modules("first").build(":core:stlCheck", "--build-cache");

    BuildResult restored = modules("moved/second").build(":core:stlCheck", "--build-cache");

    assertThat(restoredFromCache(restored))
        .contains(
            ":core:jacocoTestCoverageVerification",
            ":core:jacocoTestReport",
            ":core:spotbugsMain",
            ":it:test");
    assertThat(executed(restored))
        .containsExactlyInAnyOrder(
            ":core:jar",
            ":core:stlBugsSummary",
            ":core:stlCovSummary",
            ":core:stlCovTestedBy",
            ":core:stlCovTests",
            ":core:stlErrorProneLoader",
            ":core:stlFindings",
            ":core:stlToolchainCheck",
            ":it:stlCovTests",
            ":it:stlErrorProneLoader",
            ":it:stlFindings",
            ":it:stlToolchainCheck");
    assertThat(sterlingFiles("moved/second/core")).isEqualTo(sterlingFiles("first/core"));
  }

  // Error Prone's arguments name a moved build directory: in the root's, or outside the root.
  @ParameterizedTest
  @ValueSource(strings = {"build", "../elsewhere"})
  void aModulesGateIsRestoredWhenItsBuildDirectoryMoved(String parent) {
    movedBuildDirectories("first/project", parent).build(":core:stlCheck", "--build-cache");

    BuildResult restored =
        movedBuildDirectories("moved/second/project", parent)
            .build(":core:stlCheck", "--build-cache");

    assertThat(restoredFromCache(restored))
        .contains(
            ":core:compileJava",
            ":core:jacocoTestCoverageVerification",
            ":core:spotbugsMain",
            ":it:compileTestJava",
            ":it:test");
  }

  private Fixture movedBuildDirectories(String checkout, String parent) {
    Fixture fixture = modules(checkout);
    for (String module : List.of("core", "it")) {
      String script = module + "/build.gradle.kts";
      fixture.file(
          script,
          fixture.read(script)
              + "\nlayout.buildDirectory = rootDir.resolve(\""
              + parent
              + "/${project.name}\")\n");
    }
    return fixture;
  }

  private static List<String> executed(BuildResult result) {
    return result.tasks(TaskOutcome.SUCCESS).stream().map(BuildTask::getPath).toList();
  }

  private static List<String> restoredFromCache(BuildResult result) {
    return result.tasks(TaskOutcome.FROM_CACHE).stream().map(BuildTask::getPath).toList();
  }

  // Every file Sterling wrote for a module, by its path under build/sterling.
  private Map<String, String> sterlingFiles(String module) {
    Path root = dir.resolve(module).resolve("build/sterling");
    try (Stream<Path> files = Files.walk(root)) {
      Map<String, String> contents = new TreeMap<>();
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        // ISO-8859-1 keeps every byte of the coverage data, which isn't text.
        contents.put(
            root.relativize(file).toString(), Files.readString(file, StandardCharsets.ISO_8859_1));
      }
      return contents;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
