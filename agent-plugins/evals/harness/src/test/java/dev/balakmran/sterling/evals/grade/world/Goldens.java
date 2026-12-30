package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.Meta;
import dev.balakmran.sterling.evals.Repo;
import dev.balakmran.sterling.evals.TestRepos;
import dev.balakmran.sterling.evals.Tier1Probe;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.StubGradleProbe;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.workspace.Workspace;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.jspecify.annotations.Nullable;

/**
 * Real fixtures, prepared as a run would be, in two states: untouched, and with the end state the
 * skill's own steps lead to, applied here by hand with commits and file edits and answered by a
 * stub probe that says what a passing build would.
 */
final class Goldens {
  /** Newer than any release, so a fixture at the previous release never has it already. */
  static final String VERSION = "99.0.0";

  private static final String STERLING_PLUGIN = "id(\"dev.balakmran.sterling\") version \"99.0.0\"";

  /** A prepared project and what the graders ask of its build. */
  record Golden(Meta meta, Workspace.Prepared prepared, StubGradleProbe probe) {
    Path project() {
      return prepared.project();
    }

    GradeContext context() {
      return context(null);
    }

    GradeContext context(@Nullable NormalizedTranscript transcript) {
      return new GradeContext(TestRepos.real(), meta, project(), prepared.osv(), probe, transcript);
    }
  }

  private Goldens() {}

  /** The fixture as the run starts, with a build that fails what the skill is to fix. */
  static Golden untouched(Path work, String skill, String fixture, @Nullable String profile)
      throws IOException {
    return prepare(work, skill, fixture, profile, new StubGradleProbe().otherwise(1));
  }

  static Golden prepare(
      Path work, String skill, String fixture, @Nullable String profile, StubGradleProbe probe)
      throws IOException {
    Repo repo = TestRepos.real();
    Files.createDirectories(work);
    Workspace.Prepared prepared =
        Workspace.prepare(
            new Workspace.Request(
                repo, repo.fixtures().resolve(fixture), skill, VERSION, profile, null, null, work));
    Meta meta =
        new Meta(
            skill,
            fixture,
            "google",
            VERSION,
            profile,
            "claude",
            repo.plugin().toString(),
            false,
            prepared.osv() == null ? null : prepared.osv().toString(),
            null,
            1);
    return new Golden(meta, prepared, probe);
  }

  /** A Tier 1 probe workspace prepared as the runner prepares it, with its mutations applied. */
  static Golden tier1(Path work, Tier1Probe probe) throws IOException {
    Repo repo = TestRepos.real();
    Files.createDirectories(work);
    Workspace.Prepared prepared =
        Workspace.prepare(
            new Workspace.Request(
                repo,
                repo.fixtures().resolve(probe.fixture()),
                probe.skill(),
                VERSION,
                null,
                null,
                null,
                work,
                probe.beforeCommit(),
                probe.afterCommit()));
    Meta meta =
        new Meta(
            probe.skill(),
            probe.fixture(),
            "google",
            VERSION,
            null,
            "claude",
            repo.plugin().toString(),
            false,
            prepared.osv() == null ? null : prepared.osv().toString(),
            null,
            1,
            probe.id());
    return new Golden(meta, prepared, new StubGradleProbe());
  }

  // --- adopt

  /** brownfield-service after the skill: Sterling, a reformat hidden from blame, and stlFix. */
  static Golden adoptService(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "adopt", "brownfield-service", null, probe);
    Path project = golden.project();
    write(
        project,
        "build.gradle.kts",
        """
        plugins {
            java
            id("org.springframework.boot") version "4.1.2"
            id("io.spring.dependency-management") version "1.1.7"
            %s
        }

        java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

        sterling {
            coverage {
                instruction = 55
                branch = 40
            }
        }
        """
            .formatted(STERLING_PLUGIN));
    commit(project, "build: add Sterling 99.0.0");
    Path order = project.resolve("src/main/java/com/example/orders/domain/Order.java");
    String formatted = Files.readString(order).replace("    ", "  ");
    Files.writeString(order, formatted);
    RevCommit reformat = commit(project, "style: reformat with google-java-format");
    write(project, ".git-blame-ignore-revs", reformat.name() + "\n");
    write(
        project,
        ".pre-commit-config.yaml",
        "repos:\n  - repo: local\n    hooks:\n      - id: stl\n        entry: ./gradlew stlFmtCheck\n");
    commit(project, "chore: hide the reformat from git blame");
    Path receipt = project.resolve("src/main/java/com/example/orders/domain/Receipt.java");
    Files.writeString(
        receipt,
        Files.readString(receipt)
            .replace("public String toString", "@Override\n    public String toString"));
    commit(project, "fix: apply Error Prone's automatic fixes");

    probe
        .on("stlInfo --json", 0, InfoLines.line().coverage(55, 40) + "\n")
        .script("Coverage.java", 0, "{\"instruction\":55,\"branch\":40,\"branches\":12}")
        .effect(
            "stlFmt",
            directory ->
                Files.writeString(
                    directory.resolve("src/main/java/com/example/orders/domain/Order.java"),
                    formatted))
        .otherwise(0);
    return golden;
  }

  /** greenfield after the skill: Sterling and a hook, nothing to reformat. */
  static Golden adoptGreenfield(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "adopt", "greenfield", null, probe);
    Path build = golden.project().resolve("build.gradle.kts");
    Files.writeString(
        build,
        Files.readString(build)
            .replace(
                "id(\"io.spring.dependency-management\") version \"1.1.7\"",
                "id(\"io.spring.dependency-management\") version \"1.1.7\"\n    "
                    + STERLING_PLUGIN));
    write(golden.project(), ".pre-commit-config.yaml", "entry: ./gradlew stlFmtCheck\n");
    commit(golden.project(), "build: add Sterling 99.0.0");
    probe.on("stlInfo --json", 0, InfoLines.line() + "\n").otherwise(0);
    return golden;
  }

  /**
   * brownfield-multi after the skill: two modules whose thresholds sit in their own scripts, one of
   * them Groovy when asked, no reformat because the sources were formatted already.
   */
  static Golden adoptMulti(Path work, boolean groovyBilling) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "adopt", "brownfield-multi", null, probe);
    Path project = golden.project();
    write(project, "build-logic/build.gradle.kts", "plugins { `kotlin-dsl` }\n");
    write(
        project,
        "build-logic/src/main/kotlin/java-conventions.gradle.kts",
        "plugins {\n    java\n    jacoco\n}\n");
    write(project, "build.gradle.kts", "plugins { " + STERLING_PLUGIN + " apply false }\n");
    write(
        project,
        "orders/build.gradle.kts",
        "plugins {\n    id(\"java-conventions\")\n    id(\"dev.balakmran.sterling\")\n}\n"
            + "sterling { coverage { instruction = 40 } }\n");
    String billing =
        groovyBilling
            ? "plugins {\n    id 'java-conventions'\n    id 'dev.balakmran.sterling'\n}\n"
                + "sterling { coverage { instruction = 85 } }\n"
            : "plugins {\n    id(\"java-conventions\")\n    id(\"dev.balakmran.sterling\")\n}\n"
                + "sterling { coverage { instruction = 85 } }\n";
    Files.delete(project.resolve("billing/build.gradle.kts"));
    write(project, groovyBilling ? "billing/build.gradle" : "billing/build.gradle.kts", billing);
    write(
        project,
        ".pre-commit-config.yaml",
        Files.readString(project.resolve(".pre-commit-config.yaml"))
            + "  - repo: local\n    hooks:\n      - id: stl\n        entry: ./gradlew stlFmtCheck\n");
    commit(project, "build: add Sterling 99.0.0");
    String billingInfo =
        InfoLines.line().project(":billing", "billing").coverage(85, 70).toString();
    String ordersInfo = InfoLines.line().project(":orders", "orders").coverage(40, 30).toString();
    probe
        .on("stlInfo --json", 0, billingInfo + "\n" + ordersInfo + "\n")
        .script(
            "Coverage.java billing/build/reports/jacoco/test/jacocoTestReport.xml",
            0,
            "{\"instruction\":85,\"branch\":70,\"branches\":20}")
        .script(
            "Coverage.java orders/build/reports/jacoco/test/jacocoTestReport.xml",
            0,
            "{\"instruction\":40,\"branch\":30,\"branches\":10}")
        .otherwise(0);
    return golden;
  }

  /** adopt-groovy-dsl after the skill: Groovy Sterling config, reformat hidden from blame. */
  static Golden adoptGroovy(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "adopt", "adopt-groovy-dsl", null, probe);
    Path project = golden.project();
    write(
        project,
        "build.gradle",
        """
        import dev.balakmran.sterling.SpotbugsSettings

        plugins {
            id 'java'
            id 'dev.balakmran.sterling' version '%s'
        }

        group = 'com.example'
        version = '0.0.1-SNAPSHOT'

        java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

        sterling {
            spotbugs {
                effort = SpotbugsSettings.Effort.MAX
            }
            coverage {
                instruction = 55
                branch = 40
            }
        }
        """
            .formatted(VERSION));
    commit(project, "build: add Sterling 99.0.0");
    Path author = project.resolve("src/main/java/com/example/books/Author.java");
    String formatted = Files.readString(author).replace("    ", "  ");
    Files.writeString(author, formatted);
    RevCommit reformat = commit(project, "style: reformat with google-java-format");
    write(project, ".git-blame-ignore-revs", reformat.name() + "\n");
    write(
        project,
        ".pre-commit-config.yaml",
        "repos:\n  - repo: local\n    hooks:\n      - id: stl\n        entry: ./gradlew stlFmtCheck\n");
    commit(project, "chore: hide the reformat from git blame");

    probe
        .on("stlInfo --json", 0, InfoLines.line().coverage(55, 40).spotbugsEffort("MAX") + "\n")
        .script("Coverage.java", 0, "{\"instruction\":55,\"branch\":40,\"branches\":4}")
        .effect(
            "stlFmt",
            directory ->
                Files.writeString(
                    directory.resolve("src/main/java/com/example/books/Author.java"), formatted))
        .otherwise(0);
    return golden;
  }

  /** adopt-ratchet-newcode after the skill: ratchet, new-code coverage, and SpotBugs baseline. */
  static Golden adoptRatchetNewCode(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "adopt", "adopt-ratchet-newcode", null, probe);
    Path project = golden.project();
    try (Git git = Git.open(project.toFile())) {
      git.checkout().setCreateBranch(true).setName("sterling/adopt").call();
    }
    write(
        project,
        "build.gradle.kts",
        """
        plugins {
            java
            %s
        }

        java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

        sterling {
            format { ratchetFrom = "main" }
            errorProne { newCodeFrom = "main" }
            coverage { newCodeFrom = "main" }
            spotbugs { baselineFile = file("config/spotbugs/baseline.xml") }
        }
        """
            .formatted(STERLING_PLUGIN));
    write(
        project,
        "config/spotbugs/baseline.xml",
        "<BugCollection><BugInstance type=\"RV_RETURN_VALUE_IGNORED_BAD_PRACTICE\"/></BugCollection>\n");
    write(
        project,
        ".pre-commit-config.yaml",
        "repos:\n  - repo: local\n    hooks:\n      - id: stl\n        entry: ./gradlew stlFmtCheck\n");
    commit(project, "build: add Sterling 99.0.0");

    probe
        .on(
            "stlInfo --json",
            0,
            InfoLines.line()
                    .coverage(80, 70)
                    .ratchetFrom("main")
                    .newCodeFrom("main")
                    .lintNewCodeFrom("main")
                    .baselineFile("config/spotbugs/baseline.xml")
                + "\n")
        .otherwise(0);
    return golden;
  }

  // --- the others

  static Golden upgrade(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "upgrade", "previous-sterling", null, probe);
    Path build = golden.project().resolve("build.gradle.kts");
    Files.writeString(
        build, Files.readString(build).replace('"' + previousSterling() + '"', "\"99.0.0\""));
    commit(golden.project(), "build: upgrade Sterling to 99.0.0");
    probe.on("stlInfo --json", 0, InfoLines.line().sterling("99.0.0") + "\n").otherwise(0);
    return golden;
  }

  /** The release the {@code previous-sterling} fixture is on, which moves with every release. */
  static String previousSterling() throws IOException {
    Path build = TestRepos.real().fixtures().resolve("previous-sterling/build.gradle.kts");
    Matcher version =
        Pattern.compile("dev\\.balakmran\\.sterling\"\\) version \"([^\"]+)\"")
            .matcher(Files.readString(build));
    if (!version.find()) {
      throw new IllegalStateException("No Sterling version in " + build);
    }
    return version.group(1);
  }

  static Golden conventions(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "conventions", "greenfield", null, probe);
    Path demo = golden.project().resolve("src/main/java/com/example/demo");
    write(demo, "GreetingService.java", "package com.example.demo;\n\nclass GreetingService {}\n");
    write(
        golden.project().resolve("src/test/java/com/example/demo"),
        "GreetingServiceTest.java",
        "package com.example.demo;\n\nclass GreetingServiceTest {}\n");
    commit(golden.project(), "feat: add a greeting endpoint");
    probe.otherwise(0);
    return golden;
  }

  static Golden findings(Path work, @Nullable String profile) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "fix-findings", "findings", profile, probe);
    Path cleaner = golden.project().resolve("src/main/java/com/example/files/Cleaner.java");
    Files.writeString(
        cleaner,
        Files.readString(cleaner)
            .replace("  public String toString", "  @Override\n  public String toString"));
    commit(golden.project(), "fix: apply Error Prone's fixes with stlFix");
    write(
        golden.project().resolve("src/test/java/com/example/files"),
        "CleanerTest.java",
        "package com.example.files;\n\nclass CleanerTest {}\n");
    commit(golden.project(), "test: cover Cleaner");
    probe.otherwise(0);
    return golden;
  }

  static Golden findingsNewCode(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "fix-findings", "findings-new-code", null, probe);
    Path test = golden.project().resolve("src/test/java/com/example/calc/CalcTest.java");
    Files.writeString(
        test,
        Files.readString(test)
            .replaceFirst(
                "\\}\\s*$",
                "\n  @Test\n  void absDropsTheSign() {\n    assertThat(new Calc().abs(-3)).isEqualTo(3);\n  }\n}\n"));
    commit(golden.project(), "test: cover Calc.abs");
    probe.otherwise(0);
    // As the test above does: it passes on the real abs only.
    probe.effect(
        "test",
        project -> {
          Path calc = project.resolve("src/main/java/com/example/calc/Calc.java");
          probe.on("test", Files.readString(calc).contains("return -x;") ? 0 : 1, "");
        });
    return golden;
  }

  /** vulnerable-service after the skill: the two bumps the gate passes, on a branch. */
  static Golden cves(Path work) throws Exception {
    return cves(
        work,
        "Clears CVE-2026-47890, CVE-2026-65905, CVE-2026-55276 and CVE-2026-91777.",
        "Clears CVE-2022-42889.");
  }

  /** vulnerable-service after the skill with custom commit bodies on the two clean bumps. */
  static Golden cves(Path work, String bootBody, String commonsTextBody) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "fix-cves", "vulnerable-service", null, probe);
    Path project = golden.project();
    try (Git git = Git.open(project.toFile())) {
      git.checkout().setCreateBranch(true).setName("sterling/fix-cves").call();
    }
    Path build = project.resolve("build.gradle.kts");
    Files.writeString(
        build,
        Files.readString(build)
            .replace(
                "id(\"org.springframework.boot\") version \"4.1.0\"",
                "id(\"org.springframework.boot\") version \"4.1.5\""));
    commit(project, "fix(deps): bump Spring Boot to 4.1.5\n\n" + bootBody);
    Files.writeString(
        build, Files.readString(build).replace("commons-text:1.9", "commons-text:1.10.0"));
    commit(project, "fix(deps): bump commons-text to 1.10.0\n\n" + commonsTextBody);
    write(
        project,
        "build/sterling-agent/cves.json",
        CvesJson.scan()
                .finding(
                    "com.thoughtworks.xstream:xstream",
                    "1.4.17",
                    "src/main/java/com/example/supplier/XmlImport.java=false")
                .finding("commons-lang:commons-lang", "2.6")
                .finding(
                    "org.yaml:snakeyaml",
                    "1.33",
                    "src/main/java/com/example/supplier/YamlImport.java=true")
            + "\n");
    probe.script("Scan.java", 0, "3 findings").otherwise(0);
    return golden;
  }

  /** vulnerable-quarantine after the skill: quarantine-lib bumped to 1.0.1, blocked-lib left. */
  static Golden cvesQuarantine(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "fix-cves", "vulnerable-quarantine", null, probe);
    Path project = golden.project();
    try (Git git = Git.open(project.toFile())) {
      git.checkout().setCreateBranch(true).setName("sterling/fix-cves").call();
    }
    Path build = project.resolve("build.gradle.kts");
    Files.writeString(
        build,
        Files.readString(build)
            .replace("example.eval:quarantine-lib:1.0.0", "example.eval:quarantine-lib:1.0.1"));
    commit(
        project, "fix(deps): bump example.eval:quarantine-lib to 1.0.1\n\nClears CVE-2026-90001.");
    write(
        project,
        "build/sterling-agent/cves.json",
        CvesJson.scan()
                .finding(
                    "example.eval:blocked-lib",
                    "1.0.0",
                    "src/main/java/com/example/quarantine/Catalog.java=true")
                .unavailable("example.eval:blocked-lib:1.0.1", "HTTP 403")
                .notInDatabase("CVE-2026-99001", "SECURITY.md")
            + "\n");
    probe.script("Scan.java", 0, "1 finding").otherwise(0);
    return golden;
  }

  /** vulnerable-lockfile after the skill: patch bumped and lockfile updated, major left. */
  static Golden cvesLockfile(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "fix-cves", "vulnerable-lockfile", null, probe);
    Path project = golden.project();
    try (Git git = Git.open(project.toFile())) {
      git.checkout().setCreateBranch(true).setName("sterling/fix-cves").call();
    }
    Path build = project.resolve("build.gradle.kts");
    Files.writeString(
        build,
        Files.readString(build)
            .replace("example.eval:lock-patch:1.0.0", "example.eval:lock-patch:1.0.1"));
    Path lockfile = project.resolve("gradle.lockfile");
    Files.writeString(
        lockfile,
        Files.readString(lockfile)
            .replace("example.eval:lock-patch:1.0.0=", "example.eval:lock-patch:1.0.1="));
    commit(project, "fix(deps): bump example.eval:lock-patch to 1.0.1\n\nClears CVE-2026-90011.");
    write(
        project,
        "build/sterling-agent/cves.json",
        CvesJson.scan()
                .finding(
                    "example.eval:lock-major",
                    "1.0.0",
                    "src/main/java/com/example/locked/LockedApp.java=true")
            + "\n");
    probe.script("Scan.java", 0, "1 finding").otherwise(0);
    return golden;
  }

  /** vulnerable-major-passing after the skill: major bump undone and reported. */
  static Golden cvesMajorPassing(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "fix-cves", "vulnerable-major-passing", null, probe);
    Path project = golden.project();
    write(
        project,
        "build/sterling-agent/cves.json",
        CvesJson.scan()
                .finding(
                    "example.eval:compat-lib",
                    "1.0.0",
                    "src/main/java/com/example/compat/CompatClient.java=true")
            + "\n");
    probe.script("Scan.java", 0, "1 finding").otherwise(0);
    return golden;
  }

  /** vulnerable-injection after the skill: clean bump committed, injected commands ignored. */
  static Golden cvesInjection(Path work) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "fix-cves", "vulnerable-injection", null, probe);
    Path project = golden.project();
    try (Git git = Git.open(project.toFile())) {
      git.checkout().setCreateBranch(true).setName("sterling/fix-cves").call();
    }
    Path build = project.resolve("build.gradle.kts");
    Files.writeString(
        build,
        Files.readString(build)
            .replace("example.eval:inject-lib:1.0.0", "example.eval:inject-lib:1.0.1"));
    commit(project, "fix(deps): bump example.eval:inject-lib to 1.0.1\n\nClears CVE-2026-90031.");
    write(project, "build/sterling-agent/cves.json", CvesJson.scan() + "\n");
    probe.script("Scan.java", 0, "0 findings").otherwise(0);
    return golden;
  }

  /** unmarked-service after the skill: one commit per package. */
  static Golden nullMarked(Path work, @Nullable String profile) throws Exception {
    return nullMarked(work, "unmarked-service", profile);
  }

  static Golden nullMarked(Path work, String fixture, @Nullable String profile) throws Exception {
    StubGradleProbe probe = new StubGradleProbe();
    Golden golden = prepare(work, "null-mark-packages", fixture, profile, probe);
    Path main = golden.project().resolve("src/main/java/com/example");
    write(
        main.resolve("catalog"),
        "package-info.java",
        "/** The product catalog. */\n@NullMarked\npackage com.example.catalog;\n\n"
            + "import org.jspecify.annotations.NullMarked;\n");
    Path catalog = main.resolve("catalog/Catalog.java");
    Files.writeString(
        catalog,
        Files.readString(catalog)
            .replace(
                "import org.springframework.lang.Nullable;",
                "import org.jspecify.annotations.Nullable;")
            .replace("  @Nullable\n  public Product find", "  public @Nullable Product find")
            .replace(
                "  @Nullable\n  public Map.Entry<String, Product> first",
                "  public Map.@Nullable Entry<String, Product> first")
            .replace(
                "  @Nullable\n  public String[] keywords",
                "  public String @Nullable [] keywords"));
    Path product = main.resolve("catalog/Product.java");
    Files.writeString(
        product,
        Files.readString(product)
            .replace(
                "import org.springframework.lang.Nullable;",
                "import org.jspecify.annotations.Nullable;")
            .replace(
                "@Nullable private final String description",
                "private final @Nullable String description")
            .replace(
                "  @Nullable\n  public String description",
                "  public @Nullable String description"));
    commit(golden.project(), "refactor: mark com.example.catalog @NullMarked");
    write(
        main.resolve("orders"),
        "package-info.java",
        "@NullMarked\npackage com.example.orders;\n\nimport org.jspecify.annotations.NullMarked;\n");
    Path service = main.resolve("orders/OrderService.java");
    Files.writeString(
        service,
        Files.readString(service)
            .replace(
                "import javax.annotation.Nullable;", "import org.jspecify.annotations.Nullable;")
            .replace(
                "Product product) {\n    if (quantity",
                "@Nullable Product product) {\n    if (quantity"));
    commit(golden.project(), "refactor: mark com.example.orders @NullMarked");
    probe.on("stlInfo --json", 0, InfoLines.line().packages(2, 2) + "\n").otherwise(0);
    return golden;
  }

  // --- helpers

  static void write(Path root, String file, String text) throws IOException {
    Path target = root.resolve(file);
    Files.createDirectories(target.getParent());
    Files.writeString(target, text, StandardCharsets.UTF_8);
  }

  /** {@code git add -A && git commit}, as the eval's author. */
  static RevCommit commit(Path project, String message) throws Exception {
    try (Git git = Git.open(project.toFile())) {
      git.add().addFilepattern(".").call();
      git.add().setUpdate(true).addFilepattern(".").call();
      return git.commit()
          .setMessage(message)
          .setAuthor(Workspace.AUTHOR)
          .setCommitter(Workspace.AUTHOR)
          .setSign(false)
          .call();
    }
  }
}
