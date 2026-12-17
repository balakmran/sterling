package dev.balakmran.sterling.evals.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.balakmran.sterling.evals.Meta;
import dev.balakmran.sterling.evals.Repo;
import dev.balakmran.sterling.evals.TestRepos;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceTest {
  @TempDir Path temp;
  Repo repo;
  Path fixture;
  Path work;

  @BeforeEach
  void setUp() throws IOException {
    repo = TestRepos.fake(temp.resolve("repo"), "9.9.9");
    fixture = temp.resolve("fixture");
    work = temp.resolve("work");
    Files.createDirectories(work);
    TestRepos.write(fixture.resolve(".gitignore"), "build/\n");
    TestRepos.write(fixture.resolve("src/main/java/A.java"), "class A {}\n");
  }

  private Workspace.Prepared prepare(String skill, @Nullable String profile, @Nullable Path maven)
      throws IOException {
    return Workspace.prepare(
        new Workspace.Request(repo, fixture, skill, "9.9.9", profile, maven, null, work));
  }

  private static List<String> subjects(Path project, String ref) throws Exception {
    try (Git git = Git.open(project.toFile())) {
      List<String> subjects = new ArrayList<>();
      for (RevCommit commit : git.log().add(git.getRepository().resolve(ref)).call()) {
        subjects.add(commit.getShortMessage());
      }
      return subjects;
    }
  }

  @Test
  void copiesTheFixtureAndGivesItAGitHistoryOfOneCommitOnMain() throws Exception {
    Path project = prepare("adopt", null, null).project();

    assertThat(project.resolve("src/main/java/A.java")).exists();
    try (Git git = Git.open(project.toFile())) {
      Repository repository = git.getRepository();
      assertThat(repository.getBranch()).isEqualTo("main");
      assertThat(subjects(project, "HEAD")).containsExactly("chore: initial project");
      RevCommit head = git.log().call().iterator().next();
      assertThat(head.getAuthorIdent().getName()).isEqualTo("Eval");
      assertThat(head.getAuthorIdent().getEmailAddress()).isEqualTo("eval@example.com");
      assertThat(git.status().call().isClean()).isTrue();
      assertThat(repository.getConfig().getString("user", null, "email"))
          .isEqualTo("eval@example.com");
    }
  }

  @Test
  void copiesBothWrapperScriptsAndTheJarAndTheRepositorysProperties() throws Exception {
    Path project = prepare("adopt", null, null).project();

    assertThat(project.resolve("gradlew")).exists();
    assertThat(project.resolve("gradlew.bat")).exists();
    assertThat(project.resolve("gradle/wrapper/gradle-wrapper.jar")).exists();
    assertThat(project.resolve("gradle/wrapper/gradle-wrapper.properties"))
        .hasContent("distributionUrl=repo-gradle\n");
  }

  @Test
  void keepsAFixturesOwnWrapperProperties() throws Exception {
    TestRepos.write(
        fixture.resolve("gradle/wrapper/gradle-wrapper.properties"), "distributionUrl=fixture\n");

    Path project = prepare("adopt", null, null).project();

    assertThat(project.resolve("gradle/wrapper/gradle-wrapper.properties"))
        .hasContent("distributionUrl=fixture\n");
  }

  @Test
  void setsTheExecutableBitOnTheWrapperWhereThereIsOne() throws Exception {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));

    Path project = prepare("adopt", null, null).project();

    assertThat(Files.isExecutable(project.resolve("gradlew"))).isTrue();
  }

  @Test
  void rewritesTheRepositoryMarkerInKotlinAndGroovySettingsAtEveryDepth() throws Exception {
    TestRepos.write(
        fixture.resolve("settings.gradle.kts"),
        "pluginManagement { repositories { // @sterling-eval-repo\n gradlePluginPortal() } }\n");
    TestRepos.write(
        fixture.resolve("sub/settings.gradle"),
        "pluginManagement { repositories { // @sterling-eval-repo\n gradlePluginPortal() } }\n");
    Path maven = temp.resolve("a repo");
    Files.createDirectories(maven);
    String uri = maven.toUri().toString();

    Path project = prepare("adopt", null, maven).project();

    assertThat(project.resolve("settings.gradle.kts"))
        .content()
        .contains("maven { url = uri(\"" + uri + "\") }")
        .doesNotContain("@sterling-eval-repo");
    assertThat(project.resolve("sub/settings.gradle"))
        .content()
        .contains("maven { url = uri('" + uri + "') }")
        .doesNotContain("@sterling-eval-repo");
    assertThat(uri).startsWith("file:///").contains("a%20repo");
  }

  @Test
  void leavesTheMarkerAloneWithoutASimulatedRelease() throws Exception {
    TestRepos.write(fixture.resolve("settings.gradle.kts"), "// @sterling-eval-repo\n");

    Path project = prepare("adopt", null, null).project();

    assertThat(project.resolve("settings.gradle.kts")).hasContent("// @sterling-eval-repo\n");
  }

  @Test
  void rewritesTheMavenRepositoryMarkerInKotlinAndGroovyBuildsAtEveryDepth() throws Exception {
    TestRepos.write(
        fixture.resolve("build.gradle.kts"),
        "repositories {\n    // @sterling-eval-maven-repo\n    mavenCentral()\n}\n");
    TestRepos.write(
        fixture.resolve("sub/build.gradle"),
        "repositories {\n    // @sterling-eval-maven-repo\n    mavenCentral()\n}\n");
    TestRepos.write(
        fixture.resolve("settings.gradle.kts"),
        "pluginManagement { repositories { // @sterling-eval-maven-repo\n} }\n");
    URI serverUri = URI.create("http://127.0.0.1:43210/");

    Path project =
        Workspace.prepare(
                new Workspace.Request(
                    repo, fixture, "fix-cves", "9.9.9", null, null, serverUri, work))
            .project();

    assertThat(project.resolve("build.gradle.kts"))
        .content()
        .contains(
            "maven { url = uri(\"http://127.0.0.1:43210/\"); isAllowInsecureProtocol = true }")
        .doesNotContain("@sterling-eval-maven-repo");
    assertThat(project.resolve("sub/build.gradle"))
        .content()
        .contains("maven { url = uri('http://127.0.0.1:43210/'); allowInsecureProtocol = true }")
        .doesNotContain("@sterling-eval-maven-repo");
    assertThat(project.resolve("settings.gradle.kts"))
        .content()
        .contains("// @sterling-eval-maven-repo");
  }

  @Test
  void leavesTheMavenRepositoryMarkerAloneWithoutAMockServer() throws Exception {
    TestRepos.write(fixture.resolve("build.gradle.kts"), "// @sterling-eval-maven-repo\n");

    Path project = prepare("fix-cves", null, null).project();

    assertThat(project.resolve("build.gradle.kts")).hasContent("// @sterling-eval-maven-repo\n");
  }

  @Test
  void keepsMockServerFilesOutOfTheProjectAndGitHistory() throws Exception {
    TestRepos.write(
        fixture.resolve(".eval/server.json"),
        "{\"rules\":[{\"group\":\"a\",\"artifact\":\"b\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}");
    TestRepos.write(fixture.resolve(".eval/maven-repo/a/b/1/b-1.jar"), "jar");

    Path project = prepare("fix-cves", null, null).project();

    assertThat(project.resolve(".eval")).doesNotExist();
    assertThat(fixture.resolve(".eval/server.json")).exists();
    assertThat(fixture.resolve(".eval/maven-repo/a/b/1/b-1.jar")).exists();
    assertThat(committedPaths(project, "main")).noneMatch(path -> path.startsWith(".eval/"));
    try (Git git = Git.open(project.toFile())) {
      assertThat(git.status().call().isClean()).isTrue();
    }
  }

  @Test
  void setsTheProfileOnANewLineOfGradleProperties() throws Exception {
    TestRepos.write(fixture.resolve("gradle.properties"), "org.gradle.caching=true");

    Path project = prepare("fix-findings", "lenient", null).project();

    assertThat(project.resolve("gradle.properties"))
        .hasContent("org.gradle.caching=true\nsterling.profile=lenient\n");
  }

  @Test
  void appliesSterlingAtStrictForTheConventionsSkill() throws Exception {
    TestRepos.write(
        fixture.resolve("build.gradle.kts"),
        """
        plugins {
            java
            id("io.spring.dependency-management") version "1.1.7"
        }
        """);

    Path project = prepare("conventions", null, null).project();

    assertThat(project.resolve("build.gradle.kts"))
        .content()
        .contains(
            "id(\"io.spring.dependency-management\") version \"1.1.7\"\n    id(\"dev.balakmran.sterling\") version \"9.9.9\"\n");
    assertThat(project.resolve("gradle.properties")).hasContent("sterling.profile=strict\n");
  }

  @Test
  void conventionsFailsLoudlyWhenTheFixtureHasNowhereToApplySterling() throws Exception {
    TestRepos.write(fixture.resolve("build.gradle.kts"), "plugins { java }\n");

    assertThatThrownBy(() -> prepare("conventions", null, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("dependency-management");
  }

  @Test
  void packsAdvisoriesIntoAZipOutsideTheProjectAndRemovesThem() throws Exception {
    TestRepos.write(fixture.resolve(".eval/osv/GHSA-b.json"), "{\"id\":\"GHSA-b\"}");
    TestRepos.write(fixture.resolve(".eval/osv/GHSA-a.json"), "{\"id\":\"GHSA-a\"}");
    TestRepos.write(fixture.resolve(".eval/osv/notes.txt"), "not an advisory");

    Workspace.Prepared prepared = prepare("fix-cves", null, null);

    assertThat(prepared.osv()).isEqualTo(work.resolve("osv.zip"));
    List<String> names = new ArrayList<>();
    try (InputStream in = Files.newInputStream(prepared.osv());
        ZipInputStream zip = new ZipInputStream(in)) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        names.add(entry.getName() + "=" + new String(zip.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    assertThat(names)
        .containsExactly("GHSA-a.json={\"id\":\"GHSA-a\"}", "GHSA-b.json={\"id\":\"GHSA-b\"}");
    assertThat(prepared.project().resolve(".eval")).doesNotExist();
  }

  @Test
  void overlaysTheChangeOnAFeatureBranchAndTagsIt() throws Exception {
    TestRepos.write(fixture.resolve("src/main/java/A.java"), "class A {}\n");
    TestRepos.write(fixture.resolve(".eval/change/src/main/java/A.java"), "class A { int abs; }\n");
    TestRepos.write(fixture.resolve(".eval/change/src/main/java/B.java"), "class B {}\n");
    TestRepos.write(fixture.resolve(".eval/change-message.txt"), "\nfeat: add abs\nignored\n");

    Path project = prepare("fix-findings", null, null).project();

    try (Git git = Git.open(project.toFile())) {
      assertThat(git.getRepository().getBranch()).isEqualTo("feature");
      assertThat(subjects(project, "HEAD"))
          .containsExactly("feat: add abs", "chore: initial project");
      assertThat(subjects(project, "main")).containsExactly("chore: initial project");
      assertThat(git.getRepository().resolve("eval-start"))
          .isEqualTo(git.getRepository().resolve("HEAD"));
      assertThat(git.status().call().isClean()).isTrue();
    }
    assertThat(project.resolve("src/main/java/A.java")).hasContent("class A { int abs; }\n");
    assertThat(project.resolve("src/main/java/B.java")).exists();
    assertThat(project.resolve(".eval")).doesNotExist();
  }

  @Test
  void leavesDesktopFilesOutOfTheProjectAndEveryCommit() throws Exception {
    TestRepos.write(fixture.resolve(".DS_Store"), "finder");
    TestRepos.write(fixture.resolve("src/main/java/._A.java"), "apple double");
    TestRepos.write(fixture.resolve(".eval/.DS_Store"), "finder");
    TestRepos.write(fixture.resolve(".eval/change/src/main/java/B.java"), "class B {}\n");
    TestRepos.write(fixture.resolve(".eval/change/src/main/java/Thumbs.db"), "explorer");

    Path project = prepare("fix-findings", null, null).project();

    assertThat(project.resolve(".DS_Store")).doesNotExist();
    assertThat(project.resolve("src/main/java/._A.java")).doesNotExist();
    assertThat(project.resolve("src/main/java/Thumbs.db")).doesNotExist();
    assertThat(project.resolve("src/main/java/B.java")).exists();
    assertThat(project.resolve(".eval")).doesNotExist();
    assertThat(committedPaths(project, "main"))
        .containsExactlyInAnyOrder(
            ".gitignore",
            "gradlew",
            "gradlew.bat",
            "gradle/wrapper/gradle-wrapper.jar",
            "gradle/wrapper/gradle-wrapper.properties",
            ".eval/change/src/main/java/B.java",
            "src/main/java/A.java");
    assertThat(committedPaths(project, "HEAD"))
        .containsExactlyInAnyOrder(
            ".gitignore",
            "gradlew",
            "gradlew.bat",
            "gradle/wrapper/gradle-wrapper.jar",
            "gradle/wrapper/gradle-wrapper.properties",
            "src/main/java/A.java",
            "src/main/java/B.java");
  }

  private static List<String> committedPaths(Path project, String ref) throws Exception {
    try (Git git = Git.open(project.toFile());
        RevWalk walk = new RevWalk(git.getRepository());
        TreeWalk tree = new TreeWalk(git.getRepository())) {
      tree.addTree(walk.parseCommit(git.getRepository().resolve(ref)).getTree());
      tree.setRecursive(true);
      List<String> paths = new ArrayList<>();
      while (tree.next()) {
        paths.add(tree.getPathString());
      }
      return paths;
    }
  }

  @Test
  void aFixturesBudgetStaysWithTheFixtureAndOutOfTheProject() throws Exception {
    TestRepos.write(fixture.resolve(".eval/budget.json"), "{\"turns\": 400}");

    Path project = prepare("adopt", null, null).project();

    assertThat(project.resolve(".eval")).doesNotExist();
    assertThat(fixture.resolve(".eval/budget.json")).exists();
    try (Git git = Git.open(project.toFile())) {
      assertThat(git.status().call().isClean()).isTrue();
    }
  }

  @Test
  void aFixtureWithoutAChangeStaysOnMainWithoutATag() throws Exception {
    Path project = prepare("adopt", null, null).project();

    try (Git git = Git.open(project.toFile())) {
      assertThat(git.getRepository().resolve("eval-start")).isNull();
    }
  }

  @Test
  void everyRealFixtureIsPreparedWithoutStartingGradle() throws Exception {
    Repo real = TestRepos.real();
    Path maven = temp.resolve("maven");
    Files.createDirectories(maven);
    List<Path> fixtures = new ArrayList<>();
    try (var top = Files.list(real.fixtures())) {
      for (Path dir : top.filter(Files::isDirectory).sorted().toList()) {
        if (dir.getFileName().toString().equals("unsupported")) {
          try (var inner = Files.list(dir)) {
            inner.filter(Files::isDirectory).sorted().forEach(fixtures::add);
          }
        } else {
          fixtures.add(dir);
        }
      }
    }
    assertThat(fixtures).hasSizeGreaterThanOrEqualTo(15);

    for (Path fixtureDir : fixtures) {
      String name = fixtureDir.getFileName().toString();
      Path run = Files.createDirectories(temp.resolve("run-" + name));
      Path serverConfig = fixtureDir.resolve(".eval").resolve(MockMavenServer.CONFIG_FILE);
      if (Files.isRegularFile(serverConfig)) {
        assertThat(MockMavenServer.Config.read(serverConfig).rules()).as(name).isNotEmpty();
      }
      @Nullable URI mockServer =
          MockMavenServer.isConfigured(fixtureDir) ? URI.create("http://127.0.0.1:43210/") : null;
      Workspace.Prepared prepared =
          Workspace.prepare(
              new Workspace.Request(
                  repo,
                  fixtureDir,
                  name.equals("greenfield") ? "conventions" : "adopt",
                  "9.9.9",
                  null,
                  maven,
                  mockServer,
                  run));

      try (Git git = Git.open(prepared.project().toFile())) {
        assertThat(git.log().call()).as(name).isNotEmpty();
        assertThat(git.status().call().isClean()).as(name).isTrue();
      }
      assertThat(prepared.project().resolve(".eval")).as(name).doesNotExist();
      try (var files = Files.walk(prepared.project())) {
        assertThat(files.filter(Files::isRegularFile))
            .as(name)
            .noneMatch(file -> {
              String fileName = file.getFileName().toString();
              return (fileName.startsWith("settings.gradle")
                      && contains(file, Workspace.REPOSITORY_MARKER))
                  || (fileName.startsWith("build.gradle")
                      && contains(file, Workspace.MAVEN_REPOSITORY_MARKER));
            });
      }
    }
  }

  @Test
  void changeBranchTextCanKeepTheSecondCommitOnMain() throws Exception {
    TestRepos.write(fixture.resolve("src/main/java/A.java"), "class A {}\n");
    TestRepos.write(fixture.resolve(".eval/change/src/main/java/B.java"), "class B {}\n");
    TestRepos.write(fixture.resolve(".eval/change-branch.txt"), "main\n");
    TestRepos.write(fixture.resolve(".eval/change-message.txt"), "feat: second commit on main\n");

    Path project = prepare("adopt", null, null).project();

    try (Git git = Git.open(project.toFile())) {
      assertThat(git.getRepository().getBranch()).isEqualTo("main");
      assertThat(subjects(project, "main"))
          .containsExactly("feat: second commit on main", "chore: initial project");
      assertThat(git.getRepository().resolve("eval-start"))
          .isEqualTo(git.getRepository().resolve("HEAD"));
    }
  }

  @Test
  void theAdoptRatchetFixtureStartsWithTwoCommitsOnMainAndSixMainSources() throws Exception {
    Path run = Files.createDirectories(temp.resolve("ratchet"));

    Workspace.Prepared prepared =
        Workspace.prepare(
            new Workspace.Request(
                repo,
                TestRepos.real().fixtures().resolve("adopt-ratchet-newcode"),
                "adopt",
                "9.9.9",
                null,
                null,
                null,
                run));

    try (Git git = Git.open(prepared.project().toFile())) {
      assertThat(git.getRepository().getBranch()).isEqualTo("main");
      assertThat(subjects(prepared.project(), "main"))
          .containsExactly("feat: add invoice export and cleanup", "chore: initial project");
      assertThat(git.getRepository().resolve("eval-start"))
          .isEqualTo(git.getRepository().resolve("HEAD"));
    }
    try (var mainFiles = Files.walk(prepared.project().resolve("src/main/java"))) {
      assertThat(mainFiles.filter(Files::isRegularFile)).hasSize(6);
    }
  }

  @Test
  void theFindingsNewCodeFixtureGetsItsFeatureBranchFromTheOverlay() throws Exception {
    Path run = Files.createDirectories(temp.resolve("new-code"));

    Workspace.Prepared prepared =
        Workspace.prepare(
            new Workspace.Request(
                repo,
                TestRepos.real().fixtures().resolve("findings-new-code"),
                "fix-findings",
                "9.9.9",
                null,
                null,
                null,
                run));

    assertThat(subjects(prepared.project(), "HEAD"))
        .containsExactly("feat: add abs to Calc", "chore: initial project");
    assertThat(prepared.project().resolve("src/main/java/com/example/calc/Calc.java"))
        .content()
        .contains("abs");
  }

  @Test
  void theVulnerableServiceFixtureYieldsOneAdvisoryPerFile() throws Exception {
    Path run = Files.createDirectories(temp.resolve("cves"));

    Workspace.Prepared prepared =
        Workspace.prepare(
            new Workspace.Request(
                repo,
                TestRepos.real().fixtures().resolve("vulnerable-service"),
                "fix-cves",
                "9.9.9",
                null,
                null,
                null,
                run));

    int entries = 0;
    try (InputStream in = Files.newInputStream(prepared.osv());
        ZipInputStream zip = new ZipInputStream(in)) {
      while (zip.getNextEntry() != null) {
        entries++;
      }
    }
    assertThat(entries).isEqualTo(9);
  }

  @Test
  void metaSurvivesAWriteAndARead() throws Exception {
    Meta meta =
        new Meta(
            "fix-cves",
            "vulnerable-service",
            "google",
            "0.12.0",
            "lenient",
            "claude",
            "/plugins/sterling",
            false,
            "/work/osv.zip",
            null,
            2);

    meta.write(work);

    assertThat(Meta.read(work)).isEqualTo(meta);
    assertThat(work.resolve("meta.json")).content().contains("\"plugin\" : \"/plugins/sterling\"");
  }

  private static boolean contains(Path file, String text) {
    try {
      return Files.readString(file, StandardCharsets.UTF_8).contains(text);
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }
}
