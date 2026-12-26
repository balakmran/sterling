package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import groovy.json.JsonSlurper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The {@code fix-cves} skill's {@code Scan.java}, against a Maven repository and an advisory
 * database made for each test, so new advisories never change a result.
 */
class CveScanTest extends ScriptTest {
  private static final String RESULT = "build/sterling-agent/cves.json";

  // The advisories of this test's database, by file name.
  private final Map<String, String> advisories = new LinkedHashMap<>();

  CveScanTest() {
    super("fix-cves");
  }

  @BeforeEach
  void project() {
    javaProject();
  }

  @Test
  void matchesVersionsInMavensOrder() {
    advisory("RANGE", "t:range", events("introduced", "1.2", "fixed", "1.10"));
    advisory("LAST", "t:last", events("introduced", "0", "last_affected", "2.6"));
    advisory("FINAL", "t:final", events("introduced", "0", "fixed", "4.2.0.Final"));
    advisory("GUAVA", "t:guava", events("introduced", "0", "fixed", "32.0.0-android"));
    advisory("CANDIDATE", "t:candidate", events("introduced", "0", "fixed", "2.0GA"));
    advisory("LISTED", "t:listed", "\"versions\": [\"1.81\"]");
    advisory(
        "TWICE",
        "t:twice",
        events("introduced", "0", "fixed", "1.5", "introduced", "2.0", "fixed", "2.3"));
    advisory("MILESTONE", "t:milestone", events("introduced", "8.0.0.RC1", "fixed", "8.0.37"));
    // "introduced" comes first at the same version, whatever the order in the file.
    advisory(
        "SAME",
        "t:same",
        events("fixed", "2.0", "introduced", "2.0", "introduced", "0", "introduced", "0"));
    // A range of commits says nothing about versions.
    advisory(
        "COMMITS",
        "t:commits",
        events("introduced", "0", "fixed", "9f3c").replace("ECOSYSTEM", "GIT"));
    database(
        "WITHDRAWN",
        """
        {"id": "WITHDRAWN", "modified": "2026-01-01T00:00:00Z", "withdrawn": "2026-01-02T00:00:00Z",
         "affected": [{"package": {"ecosystem": "Maven", "name": "t:range"},
                       "versions": ["1.1", "1.10"]}]}
        """);
    Map<String, List<String>> vulnerable =
        Map.of(
            "range", List.of("1.2", "1.9", "1.10-RC1"),
            "last", List.of("2.6"),
            "final", List.of("4.1.9.Final", "4.2.0.CR1"),
            "guava", List.of("31.1-jre"),
            "candidate", List.of("2.0_rc11"),
            "listed", List.of("1.81.0"),
            "twice", List.of("1.4", "2.0"),
            "milestone", List.of("8.0.0-RC3", "8.0.0.RC10"),
            "same", List.of("1.9"));
    Map<String, List<String>> clean =
        Map.of(
            "range", List.of("1.1", "1.10", "1.10.0"),
            "last", List.of("2.6.1"),
            "final", List.of("4.2.0.Final", "4.2.0"),
            "guava", List.of("32.0.0-jre"),
            "candidate", List.of("2.0"),
            "listed", List.of("1.8", "1.82"),
            "twice", List.of("1.5", "2.3"),
            "milestone", List.of("8.0.0-M1", "8.0.37"),
            "same", List.of("2.0"),
            "commits", List.of("1.0"));
    // A classpath holds one version of a module, so the nth versions share a project.
    StringBuilder settings = new StringBuilder("rootProject.name = \"consumer\"\n");
    for (int i = 0; i < 3; i++) {
      for (Map<String, List<String>> versions : List.of(vulnerable, clean)) {
        StringBuilder dependencies = new StringBuilder();
        for (Map.Entry<String, List<String>> entry : versions.entrySet()) {
          if (i < entry.getValue().size()) {
            String coordinates = "t:" + entry.getKey() + ":" + entry.getValue().get(i);
            library(coordinates);
            dependencies.append("implementation(\"").append(coordinates).append("\")\n");
          }
        }
        String name = (versions.equals(vulnerable) ? "vulnerable" : "clean") + i;
        settings.append("include(\"").append(name).append("\")\n");
        build(name + "/", dependencies.toString());
      }
    }
    write("settings.gradle.kts", settings.toString());

    assertThat(scan().keySet())
        .containsExactlyInAnyOrderElementsOf(
            vulnerable.entrySet().stream()
                .flatMap(e -> e.getValue().stream().map(v -> "t:" + e.getKey() + ":" + v))
                .toList());
  }

  @Test
  void saysWhichLineControlsAVersionAndWhatToMoveItTo() {
    for (String name : List.of("direct", "managed", "deep", "pinned", "raised", "unfixed")) {
      library("t:" + name + ":1.0");
    }
    library("t:raised:0.9");
    library("t:tagged:v1.0");
    // The repository doesn't list versions, so the fixes the advisories name are tried.
    for (String fix : List.of("direct:2.0", "managed:1.0.1", "deep:1.1", "tagged:v2.0")) {
      library("t:" + fix);
    }
    advisory("TAGGED", "t:tagged", events("introduced", "0", "fixed", "v2.0"));
    advisory("DIRECT-1", "t:direct", events("introduced", "0", "fixed", "1.0.1"));
    // The first fix has an advisory of its own, whose fix is the version to take.
    advisory("DIRECT-2", "t:direct", events("introduced", "1.0.1", "fixed", "2.0"));
    advisory("MANAGED", "t:managed", events("introduced", "0", "fixed", "1.0.1"));
    advisory("DEEP", "t:deep", events("introduced", "0", "fixed", "1.1"));
    advisory("PINNED", "t:pinned", events("introduced", "0", "fixed", "1.0.1"));
    advisory("RAISED", "t:raised", events("introduced", "0", "fixed", "1.0.1"));
    advisory("UNFIXED", "t:unfixed", events("introduced", "0"));
    List<String> platforms = List.of("3.1.0", "3.1.4", "3.1.5-RC1", "3.2.0", "4.0.0");
    for (String version : platforms) {
      pom("t:bom:" + version, "<packaging>pom</packaging>" + managed("managed", "raised"));
    }
    listed("bom", platforms);
    for (String version : List.of("5.0.0", "5.0.2")) {
      library("t:parent:" + version, dependency("deep") + dependency("pinned"));
    }
    // A parent already on its newest release has nothing newer to offer.
    library("t:latest:1.0");
    advisory("LATEST", "t:latest", events("introduced", "0", "fixed", "1.0.1"));
    library("t:top:2.0", dependency("latest"));
    listed("top", List.of("2.0"));
    write("settings.gradle.kts", "rootProject.name = \"consumer\"\ninclude(\"lib\")\n");
    build(
        "",
        """
        implementation(platform("t:bom:3.1.0"))
        implementation("t:direct:1.0")
        implementation("t:managed")
        implementation("t:raised:0.9")
        implementation("t:tagged:v1.0")
        implementation("t:parent:5.0.0")
        implementation("t:top:2.0")
        constraints { implementation("t:pinned:1.0") }
        testImplementation("t:unfixed:1.0")
        implementation(project(":lib"))
        """);
    build("lib/", "implementation(\"t:direct:1.0\")");

    Map<String, Map<String, Object>> found = scan();

    assertThat(found)
        .containsOnlyKeys(
            "t:direct:1.0",
            "t:managed:1.0",
            "t:deep:1.0",
            "t:pinned:1.0",
            "t:raised:1.0",
            "t:tagged:v1.0",
            "t:latest:1.0",
            "t:unfixed:1.0");
    assertThat(found.get("t:direct:1.0"))
        .containsEntry("lowestClean", "2.0")
        .containsEntry("jump", "major")
        .containsEntry("controlledBy", List.of("direct"))
        .containsEntry("projects", List.of(":", ":lib"));
    assertThat(found.get("t:tagged:v1.0")).containsEntry("jump", "major");
    assertThat(found.get("t:managed:1.0"))
        .containsEntry("lowestClean", "1.0.1")
        .containsEntry("jump", "patch")
        .containsEntry("controlledBy", List.of("platform t:bom:3.1.0"))
        .containsEntry(
            "newer", Map.of("t:bom:3.1.0", Map.of("sameMinor", "3.1.4", "sameMajor", "3.2.0")));
    // The platform decides here, although the build names a version too.
    assertThat(found.get("t:raised:1.0"))
        .containsEntry("controlledBy", List.of("platform t:bom:3.1.0"));
    assertThat(found.get("t:deep:1.0"))
        .containsEntry("jump", "minor")
        .containsEntry("controlledBy", List.of("transitive t:parent:5.0.0"))
        .containsEntry("path", List.of("t:parent:5.0.0", "t:deep:1.0"));
    // A fix that isn't in the repository can't be taken.
    assertThat(found.get("t:pinned:1.0"))
        .containsEntry("controlledBy", List.of("constraint"))
        .containsEntry("lowestClean", null)
        .containsEntry("unavailable", Map.of("t:pinned:1.0.1", "not found"));
    Map<String, Object> none = new HashMap<>();
    none.put("sameMinor", null);
    none.put("sameMajor", null);
    assertThat(found.get("t:latest:1.0")).containsEntry("newer", Map.of("t:top:2.0", none));
    assertThat(found.get("t:unfixed:1.0"))
        .containsEntry("lowestClean", null)
        .containsEntry("successors", Map.of())
        .containsEntry("scopes", List.of("testRuntimeClasspath"));
  }

  @Test
  void suggestsTheLowestCleanReleaseOfTheSameVariant() {
    // Advisories often name one variant only: here Android's, and the one for Java 11.
    advisory("FLAVOUR", "t:flavour", events("introduced", "0", "fixed", "32.0.0-android"));
    listed("flavour", List.of("31.1-jre", "32.0.0-android", "32.0.0-jre", "33.0.0-jre"));
    advisory(
        "DRIVER",
        "t:driver",
        "\"ranges\": [%s, %s]"
            .formatted(
                range("introduced", "12.8.0.jre11", "fixed", "12.8.2.jre11"),
                range("introduced", "12.10.0.jre11", "fixed", "12.10.2.jre11")));
    listed(
        "driver",
        List.of(
            "12.8.1.jre8", "12.10.0.jre8", "12.12.0.jre11", "12.12.0.jre8-preview", "13.0.0.jre8"));
    // The only later release is affected once its variant is set aside, so it isn't less
    // vulnerable.
    advisory(
        "VARIANT",
        "t:variant",
        "\"ranges\": [%s, %s]"
            .formatted(
                range("introduced", "12.8.0.jre11", "fixed", "12.8.2.jre11"),
                range("introduced", "12.10.0.jre11", "fixed", "12.10.2.jre11")));
    listed("variant", List.of("12.8.1.jre8", "12.10.0.jre8"));
    // No fix is named, and still there are later releases without the problem.
    advisory("OPEN", "t:open", events("introduced", "0", "last_affected", "1.2"));
    listed("open", List.of("1.2", "1.3-preview1", "1.3-RC1", "1.3.1", "1.4"));
    // The fix isn't in the repository, so it can't be suggested.
    advisory("ABSENT", "t:absent", events("introduced", "0", "fixed", "1.0.1"));
    listed("absent", List.of("1.0", "1.0.3"));
    // A date isn't a later version of 2.6.
    advisory("DATED", "t:dated", events("introduced", "0", "last_affected", "2.6"));
    listed("dated", List.of("2.6", "20030203.000129"));
    advisory("WORSE", "t:worse", events("introduced", "0"));
    advisory("WORSE-2", "t:worse", events("introduced", "0", "fixed", "1.5"));
    listed("worse", List.of("1.0", "1.4", "1.5", "1.6"));
    // Later patches have more fixes; one that is affected again is passed over.
    advisory("PATCHED", "t:patched", events("introduced", "0", "fixed", "1.0.1"));
    advisory("PATCHED-2", "t:patched", events("introduced", "1.0.3", "fixed", "1.0.4"));
    listed("patched", List.of("1.0", "1.0.1", "1.0.2", "1.0.3", "1.1.0"));
    StringBuilder dependencies = new StringBuilder();
    for (String used :
        List.of(
            "flavour:31.1-jre",
            "driver:12.8.1.jre8",
            "variant:12.8.1.jre8",
            "open:1.2",
            "absent:1.0",
            "dated:2.6",
            "worse:1.0",
            "patched:1.0")) {
      library("t:" + used);
      dependencies.append("implementation(\"t:").append(used).append("\")\n");
    }
    build("", dependencies.toString());

    Map<String, Map<String, Object>> found = scan();

    Map<String, Object> clean = new LinkedHashMap<>();
    found.forEach((module, finding) -> clean.put(module, finding.get("lowestClean")));
    Map<String, Object> expected = new LinkedHashMap<>();
    expected.put("t:flavour:31.1-jre", "32.0.0-jre");
    expected.put("t:driver:12.8.1.jre8", "13.0.0.jre8");
    expected.put("t:variant:12.8.1.jre8", null);
    expected.put("t:open:1.2", "1.3.1");
    expected.put("t:absent:1.0", "1.0.3");
    expected.put("t:dated:2.6", null);
    expected.put("t:worse:1.0", null);
    expected.put("t:patched:1.0", "1.0.1");
    assertThat(clean).containsExactlyInAnyOrderEntriesOf(expected);
    Map<String, Object> newest = new LinkedHashMap<>();
    found.forEach((module, finding) -> newest.put(module, finding.get("newestCleanPatch")));
    expected.put("t:patched:1.0", "1.0.2");
    assertThat(newest).containsExactlyInAnyOrderEntriesOf(expected);
    assertThat(found.get("t:worse:1.0"))
        .containsEntry("leastVulnerable", Map.of("version", "1.5", "advisories", List.of("WORSE")));
    assertThat(found.get("t:variant:12.8.1.jre8")).containsEntry("leastVulnerable", null);
  }

  @Test
  void namesThePlatformThatSetsTheVersionHoweverItArrives() {
    for (String name : List.of("shared", "both", "ruled")) {
      library("t:" + name + ":1.0");
      library("t:" + name + ":1.1");
      advisory(name, "t:" + name, events("introduced", "0", "fixed", "1.2"));
    }
    pom("t:bom:1.0", "<packaging>pom</packaging>" + managed("shared", "both"));
    pom(
        "t:other:1.0",
        "<packaging>pom</packaging>"
            + managed("both").replace("<version>1.0</version>", "<version>1.1</version>"));
    listed("bom", List.of("1.0", "1.0.1"));
    write(
        "settings.gradle.kts",
        "rootProject.name = \"consumer\"\ninclude(\"lib\", \"rules\", \"app\")\n");
    write(
        "rules/build.gradle.kts",
        """
        plugins { `java-platform` }

        dependencies { constraints { api("t:ruled:1.1") } }
        """);
    build(
        "lib/",
        """
        implementation(platform("t:bom:1.0"))
        implementation(platform("t:other:1.0"))
        implementation(platform(project(":rules")))
        """);
    build(
        "app/",
        """
        implementation(project(":lib"))
        implementation("t:shared")
        implementation("t:both")
        implementation("t:ruled")
        """);
    write("build.gradle.kts", "");

    Map<String, Map<String, Object>> found = scan();

    assertThat(found).containsOnlyKeys("t:shared:1.0", "t:both:1.1", "t:ruled:1.1");
    assertThat(found.get("t:shared:1.0"))
        .containsEntry("controlledBy", List.of("platform t:bom:1.0"))
        .containsEntry(
            "newer", Map.of("t:bom:1.0", Map.of("sameMinor", "1.0.1", "sameMajor", "1.0.1")));
    // Both platforms set a version, and the higher one wins.
    assertThat(found.get("t:both:1.1"))
        .containsEntry("controlledBy", List.of("platform t:other:1.0"));
    assertThat(found.get("t:ruled:1.1"))
        .containsEntry("controlledBy", List.of("constraint in project :rules"));
  }

  @Test
  void readsTheVersionsSpringsPluginsManage() {
    advisory("SPRING", "org.springframework:spring-jcl", events("introduced", "0"));
    advisory("CORE", "org.springframework:spring-core", events("introduced", "0"));
    for (String name : List.of("cloud", "own")) {
      library("t:" + name + ":1.0");
      advisory(name, "t:" + name, events("introduced", "0"));
    }
    advisory("SLF4J", "org.slf4j:slf4j-api", events("introduced", "0"));
    pom("t:bom:1.0", "<packaging>pom</packaging>" + managed("cloud"));
    write(
        "build.gradle.kts",
        """
        plugins {
            java
            id("org.springframework.boot") version "4.1.2"
            id("io.spring.dependency-management") version "1.1.7"
        }

        repositories {
            mavenCentral()
            maven(rootDir.resolve("repo"))
        }

        extra["slf4j.version"] = "2.0.16"

        dependencyManagement {
            imports { mavenBom("t:bom:1.0") }
            dependencies { dependency("t:own:1.0") }
        }

        dependencies {
            implementation("org.springframework:spring-core")
            implementation("org.slf4j:slf4j-api")
            implementation("t:cloud")
            implementation("t:own")
        }
        """);

    Map<String, Object> controlled = new LinkedHashMap<>();
    scan().values().forEach(f -> controlled.put((String) f.get("module"), f.get("controlledBy")));

    assertThat(controlled)
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                "org.springframework:spring-core",
                List.of("platform org.springframework.boot:spring-boot-dependencies:4.1.2"),
                "t:cloud",
                List.of("platform t:bom:1.0"),
                // The build's own entry, and a version of Boot's that the build changes.
                "t:own",
                List.of("constraint"),
                "org.slf4j:slf4j-api",
                List.of("constraint")));
  }

  @Test
  void tellsARedirectFromAModuleWithCode() {
    pom(
        "t:old:1.0",
        """
        <distributionManagement><relocation>
          <groupId>t.renamed</groupId><artifactId>new</artifactId><version>1.0</version>
        </relocation></distributionManagement>
        """);
    library("t.renamed:new:1.0");
    library("t:copied:1.0");
    advisory("OLD", "t:old", events("introduced", "0"));
    // A redirect whose later release has no advisory still names where it went.
    for (String version : List.of("1.0", "1.1")) {
      pom(
          "t:moved:" + version,
          "<distributionManagement><relocation><groupId>t.renamed</groupId><artifactId>new</artifactId></relocation></distributionManagement>");
    }
    listed("moved", List.of("1.0", "1.1"));
    advisory("MOVED", "t:moved", events("introduced", "0", "fixed", "1.1"));
    database(
        "COPIED",
        """
        {"id": "COPIED", "modified": "2026-01-01T00:00:00Z", "affected": [
          {"package": {"ecosystem": "Maven", "name": "t:copied"}, "ranges": [%s]},
          {"package": {"ecosystem": "Maven", "name": "t:successor"}, "ranges": [%s]}]}
        """
            .formatted(range("introduced", "0"), range("introduced", "0", "fixed", "3.0")));
    build(
        "",
        """
        implementation("t:old:1.0")
        implementation("t:copied:1.0")
        implementation("t:moved:1.0")
        """);

    Run run = runScan();
    assertThat(run.exitCode()).describedAs(run.output()).isZero();
    Map<String, Map<String, Object>> found = findings();

    assertThat(run.output())
        .contains("t:old:1.0 -> no jar, only a redirect")
        .contains("1 vulnerable of 4 modules");
    assertThat(found.get("t:old:1.0"))
        .containsEntry("jar", false)
        .containsEntry("successors", Map.of("t.renamed:new", "Maven's relocation"));
    assertThat(found.get("t:moved:1.0"))
        .containsEntry("jar", false)
        .containsEntry("lowestClean", "1.1")
        .containsEntry("successors", Map.of("t.renamed:new", "Maven's relocation"));
    assertThat(found.get("t:copied:1.0"))
        .containsEntry("jar", true)
        .containsEntry("successors", Map.of("t:successor", "named by the advisory, not checked"));
  }

  @Test
  void aJarThatIsNotDownloadedIsNotTakenForARedirect() {
    pom("t:broken:1.0", "");
    advisory("BROKEN", "t:broken", events("introduced", "0"));
    build("", "implementation(\"t:broken:1.0\")");

    Run run = runScan();

    assertThat(run.exitCode()).describedAs(run.output()).isZero();
    assertThat(run.output()).contains("1 vulnerable of 1 modules");
    assertThat(findings().get("t:broken:1.0")).containsEntry("jar", true);
  }

  @Test
  void scansEverySourceSetAndEveryModule() {
    for (String name : List.of("suite", "deep")) {
      library("t:" + name + ":1.0");
      advisory(name, "t:" + name, events("introduced", "0"));
    }
    // Gradle configures only the root project then, unless told not to.
    write("gradle.properties", read("gradle.properties") + "org.gradle.configureondemand=true\n");
    write(
        "settings.gradle.kts", "rootProject.name = \"consumer\"\ninclude(\"lib\", \"android\")\n");
    write("build.gradle.kts", "");
    write("android/build.gradle.kts", "configurations.create(\"debugRuntimeClasspath\")\n");
    build("lib/", "runtimeOnly(\"t:deep:1.0\")");
    write(
        "lib/build.gradle.kts",
        read("lib/build.gradle.kts")
            + """

            testing.suites.register<JvmTestSuite>("integrationTest") {
                useJUnitJupiter("0")
                dependencies { implementation("t:suite:1.0") }
            }

            configurations.named("integrationTestRuntimeClasspath") {
                exclude(group = "org.junit.jupiter")
                exclude(group = "org.junit.platform")
            }
            """);

    Run run = runScan();

    assertThat(run.exitCode()).describedAs(run.output()).isZero();
    assertThat(run.output()).contains("Not scanned, no java plugin: :android");
    assertThat(findings()).containsOnlyKeys("t:suite:1.0", "t:deep:1.0");
    assertThat(findings().get("t:suite:1.0"))
        .containsEntry("scopes", List.of("integrationTestRuntimeClasspath"));
  }

  @Test
  void failsWithoutAResultWhenNoProjectCanBeScanned() {
    write("build.gradle.kts", "configurations.create(\"releaseRuntimeClasspath\")\n");
    advisory("LIB", "t:lib", events("introduced", "0"));

    assertFailedWithoutResult(runScan(), "nothing was checked. Not scanned: [:]");
  }

  @Test
  void downloadsTheDatabaseOnceAndKeepsItWhenTheServerFails() throws IOException {
    library("t:lib:1.0");
    build("", "implementation(\"t:lib:1.0\")");
    // A download with fewer advisories than this is taken for a broken one.
    for (int i = 0; i < 1000; i++) {
      advisory("LIB-" + i, i == 0 ? "t:lib" : "t:other", events("introduced", "0"));
    }
    writeZip(dir.resolve("osv.zip"), advisories);
    byte[] zip = Files.readAllBytes(dir.resolve("osv.zip"));
    advisories.put("BROKEN.json", "{\"id\": oops");
    writeZip(dir.resolve("broken.zip"), advisories);
    byte[] broken = Files.readAllBytes(dir.resolve("broken.zip"));
    AtomicInteger downloads = new AtomicInteger();
    AtomicInteger status = new AtomicInteger(200);
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/moved",
        exchange -> {
          exchange.getResponseHeaders().set("Location", "/all.zip");
          exchange.sendResponseHeaders(302, -1);
          exchange.close();
        });
    server.createContext(
        "/all.zip",
        exchange -> {
          boolean unchanged =
              "\"1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"));
          exchange.getResponseHeaders().set("ETag", "\"1\"");
          if (status.get() != 200 || unchanged) {
            exchange.sendResponseHeaders(status.get() == 200 ? 304 : status.get(), -1);
          } else {
            downloads.incrementAndGet();
            exchange.sendResponseHeaders(200, zip.length);
            exchange.getResponseBody().write(zip);
          }
          exchange.close();
        });
    server.createContext(
        "/untagged.zip",
        exchange -> {
          exchange.sendResponseHeaders(200, zip.length);
          exchange.getResponseBody().write(zip);
          exchange.close();
        });
    server.createContext(
        "/broken.zip",
        exchange -> {
          exchange.sendResponseHeaders(200, broken.length);
          exchange.getResponseBody().write(broken);
          exchange.close();
        });
    server.start();
    try {
      String host = "http://127.0.0.1:" + server.getAddress().getPort();
      String url = host + "/all.zip";

      assertThat(refreshed(host + "/moved")).isTrue();
      assertThat(refreshed(url)).isTrue();
      assertThat(downloads).hasValue(1);

      // The first server's tag says nothing about a copy from another one.
      assertThat(refreshed(host + "/untagged.zip")).isTrue();
      assertThat(refreshed(url)).isTrue();
      assertThat(downloads).hasValue(2);

      // A copy that can't be read is downloaded again, although its tag is still current.
      Files.writeString(dir.resolve("build/sterling-agent/osv-maven.zip"), "not a zip");
      assertThat(refreshed(url)).isTrue();
      assertThat(downloads).hasValue(3);

      assertThat(refreshed(host + "/broken.zip")).isFalse();
      assertThat(dir.resolve("build/sterling-agent/osv-maven.zip.part")).doesNotExist();

      status.set(503);
      assertThat(refreshed(url)).isFalse();

      Files.delete(dir.resolve("build/sterling-agent/osv-maven.zip"));
      assertFailedWithoutResult(
          run(Map.of("STERLING_OSV_DATABASE", url), "Scan.java"), "it answered 503");
    } finally {
      server.stop(0);
    }
  }

  @Test
  void namesTheProxySettingsWhenTheDatabaseCannotBeReached() throws IOException {
    library("t:lib:1.0");
    build("", "implementation(\"t:lib:1.0\")");
    int closed;
    try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
      closed = socket.getLocalPort();
    }
    String url = "http://127.0.0.1:" + closed;

    assertFailedWithoutResult(
        run(Map.of("STERLING_OSV_DATABASE", url + "/all.zip", "HTTPS_PROXY", url), "Scan.java"),
        "Gradle's JVM doesn't read HTTPS_PROXY. If a proxy is needed, set"
            + " systemProp.https.proxyHost and systemProp.https.proxyPort in"
            + " ~/.gradle/gradle.properties.");
  }

  @Test
  void skipsReleasesTheRepositoriesDoNotServe() throws IOException {
    List<String> releases = List.of("1.0", "1.0.1", "1.0.2", "1.0.3", "1.0.4", "1.1.0");
    for (String version : releases) {
      library("t:lib:" + version);
    }
    listed("lib", releases);
    advisory("LIB", "t:lib", events("introduced", "0", "fixed", "1.0.1"));
    library("t:stuck:1.0");
    listed("stuck", List.of("1.0", "1.1"));
    advisory("STUCK", "t:stuck", events("introduced", "0", "fixed", "1.1"));
    library("t:managed:1.0");
    advisory("MANAGED", "t:managed", events("introduced", "0"));
    List<String> platforms = List.of("3.1.0", "3.1.3", "3.1.4");
    for (String version : platforms) {
      pom("t:bom:" + version, "<packaging>pom</packaging>" + managed("managed"));
    }
    listed("bom", platforms);
    // A firewall may refuse the jar only, or the POM too.
    List<String> quarantined =
        List.of(
            "/t/lib/1.0.1/lib-1.0.1.jar",
            "/t/lib/1.0.4/lib-1.0.4.jar",
            "/t/stuck/1.1/stuck-1.1.pom",
            "/t/bom/3.1.4/");
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          Path file = dir.resolve("repo").resolve(path.substring(1));
          boolean head = "HEAD".equals(exchange.getRequestMethod());
          // As a repository firewall does: HEAD finds a quarantined release, GET is refused.
          if (quarantined.stream().anyMatch(path::startsWith) && !head) {
            exchange.sendResponseHeaders(403, -1);
          } else if (!Files.isRegularFile(file)) {
            exchange.sendResponseHeaders(404, -1);
          } else if (head) {
            exchange.sendResponseHeaders(200, -1);
          } else {
            byte[] body = Files.readAllBytes(file);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
          }
          exchange.close();
        });
    server.start();
    try {
      write(
          "build.gradle.kts",
          """
          plugins { java }

          repositories {
              maven {
                  url = uri("http://127.0.0.1:%d/")
                  isAllowInsecureProtocol = true
              }
          }

          dependencies {
              implementation(platform("t:bom:3.1.0"))
              implementation("t:managed")
              implementation("t:lib:1.0")
              implementation("t:stuck:1.0")
          }
          """
              .formatted(server.getAddress().getPort()));

      Run run = runScan();

      assertThat(run.exitCode()).describedAs(run.output()).isZero();
      assertThat(run.output())
          .contains(
              "t:lib:1.0 -> 1.0.3 (lowest clean 1.0.2) (not served: t:lib:1.0.1: HTTP 403,"
                  + " t:lib:1.0.4: HTTP 403)")
          .contains("3 vulnerable of 3 modules, 2 with no clean release to move to");
      Map<String, Map<String, Object>> found = findings();
      assertThat(found.get("t:lib:1.0"))
          .containsEntry("lowestClean", "1.0.2")
          .containsEntry("newestCleanPatch", "1.0.3")
          .containsEntry(
              "unavailable", Map.of("t:lib:1.0.1", "HTTP 403", "t:lib:1.0.4", "HTTP 403"));
      assertThat(found.get("t:stuck:1.0"))
          .containsEntry("lowestClean", null)
          .containsEntry("newestCleanPatch", null)
          .containsEntry("unavailable", Map.of("t:stuck:1.1", "HTTP 403"));
      assertThat(found.get("t:managed:1.0"))
          .containsEntry(
              "newer", Map.of("t:bom:3.1.0", Map.of("sameMinor", "3.1.3", "sameMajor", "3.1.3")))
          .containsEntry("unavailable", Map.of("t:bom:3.1.4", "HTTP 403"));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void listsTheAdvisoriesTheProjectNamesThatTheDatabaseDoesNotHave() {
    library("t:lib:1.0");
    database(
        "GHSA-aaaa-bbbb-cccc",
        """
        {"id": "GHSA-aaaa-bbbb-cccc", "modified": "2026-01-01T00:00:00Z",
         "aliases": ["CVE-2026-1111"],
         "affected": [{"package": {"ecosystem": "Maven", "name": "t:lib"}, "versions": ["1.0"]}]}
        """);
    build(
        "",
        """
        // Held at 1.0 for GHSA-aaaa-bbbb-cccc and CVE-2026-59273; see SECURITY.md.
        implementation("t:lib:1.0")
        """);
    write(".github/SECURITY.md", "cve-2026-59273 is fixed in 1.2. CVE-2026-1111 in 1.1.\n");
    // A build the scan doesn't run, such as one included only for its plugins, is read too.
    write("build-logic/build.gradle.kts", "// Ghsa-Dddd-eeee-ffff\n");
    // A changelog names past advisories, and other ecosystems' too.
    write("CHANGELOG.md", "CVE-2026-2222 fixed.\n");

    Run run = runScan();

    assertThat(run.exitCode()).describedAs(run.output()).isZero();
    assertThat(run.output())
        .contains(
            "Named here, not in OSV's database: CVE-2026-59273 (.github/SECURITY.md,"
                + " build.gradle.kts)");
    assertThat(result().get("notInDatabase"))
        .isEqualTo(
            List.of(
                Map.of(
                    "id",
                    "CVE-2026-59273",
                    "files",
                    List.of(".github/SECURITY.md", "build.gradle.kts")),
                Map.of(
                    "id",
                    "GHSA-dddd-eeee-ffff",
                    "files",
                    List.of("build-logic/build.gradle.kts"))));
  }

  // Whether a scan with this database says it's up to date; the finding is there either way.
  private boolean refreshed(String url) {
    Run run = run(Map.of("STERLING_OSV_DATABASE", url), "Scan.java");
    assertThat(run.exitCode()).describedAs(run.output()).isZero();
    assertThat(findings()).containsOnlyKeys("t:lib:1.0");
    boolean refreshed = read(RESULT).contains("\"refreshed\": true");
    assertThat(
            run.output().contains("Using an older copy, whose newest advisory is from 2026-01-01"))
        .describedAs(run.output())
        .isEqualTo(!refreshed);
    return refreshed;
  }

  @Test
  void listsTheFilesThatUseALibraryAndWhetherATestRunsThem() {
    library("t:lib:1.0");
    advisory("LIB", "t:lib", events("introduced", "0"));
    build("", "implementation(\"t:lib:1.0\")");
    source("main", "Plain", "import t.lib.Thing;");
    source("main", "Star", "import t.lib.*;");
    source("main", "Static", "import static t.lib.Thing.make;");
    source("main", "Other", "import t.library.Thing;");
    source("test", "PlainTest", "import t.lib.Thing;");
    write(
        "build/reports/jacoco/test/jacocoTestReport.xml",
        """
        <?xml version="1.0"?><!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
        <report name="x"><package name="app">
          <sourcefile name="Plain.java"><counter type="INSTRUCTION" missed="1" covered="4"/></sourcefile>
          <sourcefile name="Star.java"><counter type="INSTRUCTION" missed="5" covered="0"/></sourcefile>
        </package></report>
        """
            .stripLeading());

    assertThat(scan().get("t:lib:1.0"))
        .containsEntry(
            "usedBy",
            Map.of(
                "src/main/java/app/Plain.java",
                true,
                "src/main/java/app/Star.java",
                false,
                "src/main/java/app/Static.java",
                "unknown",
                "src/test/java/app/PlainTest.java",
                "test"));
  }

  @Test
  void readsEveryJarOfAModule() {
    library("t:lib:1.0");
    writeZip(dir.resolve("repo/t/lib/1.0/lib-1.0-linux.jar"), Map.of("META-INF/native/lib.so", ""));
    library("t:newer:1.0");
    writeZip(
        repositoryFile("t:newer:1.0", "jar"),
        Map.of("META-INF/versions/21/t/newer/Thing.class", ""));
    advisory("LIB", "t:lib", events("introduced", "0"));
    advisory("NEWER", "t:newer", events("introduced", "0"));
    build(
        "",
        """
        implementation("t:lib:1.0")
        implementation("t:lib:1.0:linux")
        implementation("t:newer:1.0")
        """);
    source("main", "Lib", "import t.lib.Thing;");
    source("main", "Newer", "import t.newer.Thing;");
    // Half a report says nothing about coverage, and doesn't stop the scan.
    write("build/reports/jacoco/test/jacocoTestReport.xml", "<report name=\"x\"><package");

    Run run = runScan();

    assertThat(run.exitCode()).describedAs(run.output()).isZero();
    assertThat(run.output()).contains("jacocoTestReport.xml").doesNotContain("[Fatal Error]");
    Map<String, Map<String, Object>> findings = findings();
    assertThat(findings.get("t:lib:1.0"))
        .containsEntry("usedBy", Map.of("src/main/java/app/Lib.java", "unknown"));
    assertThat(findings.get("t:newer:1.0"))
        .containsEntry("usedBy", Map.of("src/main/java/app/Newer.java", "unknown"));
  }

  @Test
  void scansAProjectWithIsolatedProjectsOn() {
    library("t:lib:1.0");
    advisory("LIB", "t:lib", events("introduced", "0"));
    build("", "implementation(\"t:lib:1.0\")");
    write(
        "gradle.properties",
        read("gradle.properties") + "org.gradle.unsafe.isolated-projects=true\n");

    assertThat(scan()).containsOnlyKeys("t:lib:1.0");
  }

  // The init script runs in an included build too, which gets none of the scan's -P properties.
  @Test
  void scansABuildWithAnIncludedBuild() {
    library("t:lib:1.0");
    advisory("LIB", "t:lib", events("introduced", "0"));
    build("", "implementation(\"t:lib:1.0\")");
    write(
        "settings.gradle.kts",
        "pluginManagement { includeBuild(\"build-logic\") }\n" + read("settings.gradle.kts"));
    write("build-logic/settings.gradle.kts", "rootProject.name = \"build-logic\"\n");
    write("build-logic/build.gradle.kts", "");

    assertThat(scan()).containsOnlyKeys("t:lib:1.0");
  }

  @Test
  void failsWithoutAResultWhenTheDatabaseCannotBeRead() throws IOException {
    library("t:lib:1.0");
    build("", "implementation(\"t:lib:1.0\")");
    Path database = dir.resolve("osv.zip");

    write(RESULT, "from an earlier scan");
    assertFailedWithoutResult(runScript(), "NoSuchFileException");

    Files.writeString(database, "not a zip");
    assertFailedWithoutResult(runScript(), "ZipException");

    writeZip(database, Map.of("README.txt", "no advisories"));
    assertFailedWithoutResult(runScript(), "only 0 advisories");
  }

  @Test
  void failsWithoutAResultWhenADependencyIsNotResolved() {
    library("t:lib:1.0");
    library("t:lib:1.1");
    advisory("LIB", "t:lib", events("introduced", "0", "fixed", "1.1"));

    build("", "implementation(\"t:missing:1.0\")");
    assertFailedWithoutResult(runScan(), ": runtimeClasspath: t:missing:1.0");

    // A bump the lockfile doesn't have yet: the old version is gone and the new one isn't there.
    build("", "implementation(\"t:lib:1.1\")");
    write(
        "build.gradle.kts",
        read("build.gradle.kts") + "dependencyLocking { lockAllConfigurations() }\n");
    write(
        "gradle.lockfile",
        "t:lib:1.0=runtimeClasspath,testRuntimeClasspath\nempty=annotationProcessor\n");
    assertFailedWithoutResult(runScan(), ": runtimeClasspath: t:lib:1.");
  }

  // t:lib:1.1, the release the scan suggests, isn't in the metadata yet.
  @Test
  void suggestsAReleaseThatDependencyVerificationDoesNotListYet() {
    library("t:lib:1.0");
    library("t:lib:1.1");
    advisory("LIB", "t:lib", events("introduced", "0", "fixed", "1.1"));
    build("", "implementation(\"t:lib:1.0\")");
    String verification = verificationMetadata(Map.of("t:lib:1.0", sha256("t:lib:1.0")));
    write("gradle/verification-metadata.xml", verification);

    Map<String, Map<String, Object>> found = scan();

    assertThat(found.get("t:lib:1.0"))
        .containsEntry("lowestClean", "1.1")
        .containsEntry("newestCleanPatch", "1.1")
        .containsEntry("unavailable", Map.of());
    assertThat(read("gradle/verification-metadata.xml")).isEqualTo(verification);
  }

  // Configuring the build runs its plugins, so the scan must not load one Gradle would refuse.
  @Test
  void failsWithoutAResultWhenABuildPluginFailsDependencyVerification() {
    library("t:lib:1.0");
    library("t:plugin:1.0");
    // Gradle reads the classes on a build's own classpath, and Thing.class is empty.
    writeZip(repositoryFile("t:plugin:1.0", "jar"), Map.of("plugin.txt", "a plugin"));
    advisory("LIB", "t:lib", events("introduced", "0"));
    build("", "implementation(\"t:lib:1.0\")");
    write(
        "build.gradle.kts",
        """
        buildscript {
            repositories { maven(rootDir.resolve("repo")) }
            dependencies { classpath("t:plugin:1.0") }
        }

        """
            + read("build.gradle.kts"));
    String lib = sha256("t:lib:1.0");
    write(
        "gradle/verification-metadata.xml",
        verificationMetadata(Map.of("t:lib:1.0", lib, "t:plugin:1.0", sha256("t:plugin:1.0"))));
    assertThat(scan()).containsOnlyKeys("t:lib:1.0");

    write(
        "gradle/verification-metadata.xml",
        verificationMetadata(Map.of("t:lib:1.0", lib, "t:plugin:1.0", "0".repeat(64))));
    assertFailedWithoutResult(runScan(), "plugin-1.0.jar (t:plugin:1.0)");
  }

  @Test
  void takesNoArgumentsAndNeedsAWrapper() throws IOException {
    assertThat(run("Scan.java", "--all").exitCode()).isEqualTo(2);

    Files.delete(dir.resolve("gradlew"));
    Files.delete(dir.resolve("gradlew.bat"));
    Run run = run("Scan.java");
    assertThat(run.exitCode()).isEqualTo(2);
    assertThat(run.output()).contains("no ./gradlew here");
  }

  private void assertFailedWithoutResult(Run run, String reason) {
    assertThat(run.exitCode()).describedAs(run.output()).isEqualTo(1);
    assertThat(run.output())
        .contains("nothing is known about this build's vulnerabilities")
        .contains(reason);
    assertThat(dir.resolve(RESULT)).doesNotExist();
  }

  private Map<String, Map<String, Object>> scan() {
    Run run = runScan();
    assertThat(run.exitCode()).describedAs(run.output()).isZero();
    return findings();
  }

  private Run runScan() {
    writeZip(dir.resolve("osv.zip"), advisories);
    return runScript();
  }

  private Run runScript() {
    return run(Map.of("STERLING_OSV_DATABASE", dir.resolve("osv.zip").toString()), "Scan.java");
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> result() {
    return (Map<String, Object>) Objects.requireNonNull(new JsonSlurper().parseText(read(RESULT)));
  }

  // Each finding by "group:name:version".
  @SuppressWarnings("unchecked")
  private Map<String, Map<String, Object>> findings() {
    return ((List<Map<String, Object>>) Objects.requireNonNull(result().get("findings")))
        .stream().collect(Collectors.toMap(f -> f.get("module") + ":" + f.get("version"), f -> f));
  }

  private void build(String directory, String dependencies) {
    write(
        directory + "build.gradle.kts",
        """
        plugins {
            java
            jacoco
        }

        repositories { maven(rootDir.resolve("repo")) }

        dependencies {
        %s
        }
        """
            .formatted(dependencies));
  }

  private void source(String set, String name, String importLine) {
    write(
        "src/%s/java/app/%s.java".formatted(set, name),
        "package app;\n\n%s\n\nclass %s {}\n".formatted(importLine, name));
  }

  private void database(String id, String json) {
    advisories.put(id + ".json", json);
  }

  private void advisory(String id, String module, String affected) {
    database(
        id,
        """
        {"id": "%s", "modified": "2026-01-01T00:00:00Z", "affected": [
          {"package": {"ecosystem": "Maven", "name": "%s"}, %s}]}
        """
            .formatted(id, module, affected));
  }

  private static String events(String... events) {
    return "\"ranges\": [" + range(events) + "]";
  }

  // One range, from pairs such as "introduced", "0", "fixed", "1.1".
  private static String range(String... events) {
    StringBuilder json = new StringBuilder("{\"type\": \"ECOSYSTEM\", \"events\": [");
    for (int i = 0; i < events.length; i += 2) {
      json.append(i == 0 ? "" : ", ");
      json.append("{\"%s\": \"%s\"}".formatted(events[i], events[i + 1]));
    }
    return json.append("]}").toString();
  }

  private void library(String coordinates) {
    library(coordinates, "");
  }

  // A module with one class, t.<name>.Thing. The scan reads class names only, so it can be empty.
  private void library(String coordinates, String dependencies) {
    pom(coordinates, "<dependencies>" + dependencies + "</dependencies>");
    String name = coordinates.split(":", -1)[1];
    writeZip(repositoryFile(coordinates, "jar"), Map.of("t/" + name + "/Thing.class", ""));
  }

  // The versions the repository has, which Gradle reads from here, each there to download.
  private void listed(String name, List<String> versions) {
    for (String version : versions) {
      if (!Files.exists(repositoryFile("t:" + name + ":" + version, "pom"))) {
        library("t:" + name + ":" + version);
      }
    }
    write(
        "repo/t/" + name + "/maven-metadata.xml",
        versions.stream()
            .collect(
                Collectors.joining(
                    "</version><version>",
                    "<metadata><groupId>t</groupId><artifactId>"
                        + name
                        + "</artifactId><versioning><versions><version>",
                    "</version></versions></versioning></metadata>")));
  }

  private void pom(String coordinates, String body) {
    String[] parts = coordinates.split(":", -1);
    write(
        dir.relativize(repositoryFile(coordinates, "pom")).toString(),
        """
        <project><modelVersion>4.0.0</modelVersion>
        <groupId>%s</groupId><artifactId>%s</artifactId><version>%s</version>%s</project>
        """
            .formatted(parts[0], parts[1], parts[2], body));
  }

  private Path repositoryFile(String coordinates, String extension) {
    String[] parts = coordinates.split(":", -1);
    return dir.resolve("repo")
        .resolve(parts[0].replace('.', '/'))
        .resolve(parts[1])
        .resolve(parts[2])
        .resolve(parts[1] + "-" + parts[2] + "." + extension);
  }

  // Checksums by coordinates, for the jars only: verify-metadata is off, so POMs aren't checked.
  private static String verificationMetadata(Map<String, String> checksums) {
    String components =
        checksums.entrySet().stream()
            .map(entry -> {
              String[] parts = entry.getKey().split(":", -1);
              return """
                  <component group="%s" name="%s" version="%s">
                    <artifact name="%s-%s.jar"><sha256 value="%s"/></artifact>
                  </component>
              """
                  .formatted(parts[0], parts[1], parts[2], parts[1], parts[2], entry.getValue());
            })
            .collect(Collectors.joining());
    return """
    <?xml version="1.0" encoding="UTF-8"?>
    <verification-metadata xmlns="https://schema.gradle.org/dependency-verification">
      <configuration>
        <verify-metadata>false</verify-metadata>
        <verify-signatures>false</verify-signatures>
      </configuration>
      <components>
    %s  </components>
    </verification-metadata>
    """
        .formatted(components);
  }

  private String sha256(String coordinates) {
    try {
      byte[] jar = Files.readAllBytes(repositoryFile(coordinates, "jar"));
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String dependency(String name) {
    return "<dependency><groupId>t</groupId><artifactId>%s</artifactId><version>1.0</version></dependency>"
        .formatted(name);
  }

  private static String managed(String... names) {
    return Stream.of(names)
        .map(CveScanTest::dependency)
        .collect(
            Collectors.joining(
                "",
                "<dependencyManagement><dependencies>",
                "</dependencies></dependencyManagement>"));
  }

  private static void writeZip(Path file, Map<String, String> entries) {
    try {
      Files.createDirectories(Objects.requireNonNull(file.getParent()));
      try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
        for (Map.Entry<String, String> entry : entries.entrySet()) {
          zip.putNextEntry(new ZipEntry(entry.getKey()));
          zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
          zip.closeEntry();
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
