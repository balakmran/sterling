package dev.balakmran.sterling.evals.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.balakmran.sterling.evals.Repo;
import dev.balakmran.sterling.evals.TestRepos;
import dev.balakmran.sterling.evals.process.Processes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SimulatedReleaseTest {
  @TempDir Path temp;

  @Test
  void copiesTheRepositoryWithoutBuildsGitOrTheEvals() throws IOException {
    Repo repo = TestRepos.fake(temp.resolve("repo"), "0.12.0");
    TestRepos.write(repo.root().resolve("sterling-gradle-plugin/build/classes/A.class"), "x");
    TestRepos.write(repo.root().resolve("sterling-gradle-plugin/src/main/A.java"), "class A {}");
    TestRepos.write(repo.root().resolve(".git"), "gitdir: elsewhere");
    TestRepos.write(repo.root().resolve(".gradle/caches"), "x");
    TestRepos.write(repo.root().resolve(".kotlin/sessions"), "x");
    TestRepos.write(repo.root().resolve("agent-plugins/evals/README.md"), "x");
    TestRepos.write(repo.root().resolve("agent-plugins/evals/harness/build/out"), "x");
    Path work = Files.createDirectories(temp.resolve("work"));

    SimulatedRelease release = SimulatedRelease.create(repo, work, "1.2.3");

    Path sim = release.root();
    assertThat(sim).isEqualTo(work.resolve("sim"));
    assertThat(sim.resolve("sterling-gradle-plugin/src/main/A.java")).exists();
    assertThat(sim.resolve("gradlew")).exists();
    assertThat(sim.resolve("sterling-gradle-plugin/build")).doesNotExist();
    assertThat(sim.resolve(".git")).doesNotExist();
    assertThat(sim.resolve(".gradle")).doesNotExist();
    assertThat(sim.resolve(".kotlin")).doesNotExist();
    assertThat(sim.resolve("agent-plugins/evals")).doesNotExist();
    assertThat(sim.resolve("agent-plugins/sterling")).exists();
    assertThat(release.mavenRepository()).isEqualTo(work.resolve("repo")).isDirectory();
  }

  @Test
  void setsTheVersionWhereAReleaseWould() throws IOException {
    Repo repo = TestRepos.fake(temp.resolve("repo"), "0.12.0");
    Path work = Files.createDirectories(temp.resolve("work"));

    SimulatedRelease release = SimulatedRelease.create(repo, work, "1.2.3");

    Path plugin = release.plugin();
    assertThat(release.root().resolve("version.txt")).hasContent("1.2.3\n");
    for (String manifest :
        new String[] {"plugin.json", ".claude-plugin/plugin.json", ".codex-plugin/plugin.json"}) {
      assertThat(plugin.resolve(manifest))
          .content()
          .contains("\"version\": \"1.2.3\"")
          .doesNotContain("0.0.1");
    }
    assertThat(plugin.resolve("skills/adopt/SKILL.md"))
        .content()
        .contains("  sterling-version: \"1.2.3\"\n")
        .contains("body 0.0.1");
    assertThat(repo.plugin().resolve("plugin.json")).content().contains("0.0.1");
  }

  @Test
  void rewritesTheRealAgentPluginsManifestsAndSkills() throws IOException {
    Path work = Files.createDirectories(temp.resolve("work"));
    Repo real = TestRepos.real();

    SimulatedRelease release = SimulatedRelease.create(real, work, "7.8.9");

    try (var skills = Files.list(release.plugin().resolve("skills"))) {
      for (Path skill : skills.filter(Files::isDirectory).toList()) {
        assertThat(skill.resolve("SKILL.md")).content().contains("sterling-version: \"7.8.9\"");
      }
    }
    assertThat(release.plugin().resolve(".codex-plugin/plugin.json"))
        .content()
        .contains("\"version\": \"7.8.9\"");
    assertThat(release.root().resolve("sterling-gradle-plugin/build.gradle.kts")).exists();
    assertThat(release.root().resolve("agent-plugins/evals")).doesNotExist();
  }

  @Test
  void stopsTheCopysDaemonAfterPublishing() throws Exception {
    assumeFalse(Processes.isWindows());
    Repo repo = TestRepos.fake(temp.resolve("repo"), "0.12.0");
    Path work = Files.createDirectories(temp.resolve("work"));
    SimulatedRelease release = SimulatedRelease.create(repo, work, "1.2.3");
    Path wrapper = release.root().resolve("gradlew");
    Path calls = work.resolve("calls.txt");
    TestRepos.write(wrapper, "#!/bin/sh\necho \"$*\" >> '" + calls + "'\n");
    wrapper.toFile().setExecutable(true);

    release.publish(work);

    assertThat(Files.readAllLines(calls))
        .hasSize(2)
        .satisfiesExactly(
            publish -> assertThat(publish).contains("publishAllPublicationsToEvalRepository"),
            stop -> assertThat(stop).isEqualTo("--stop"));
  }

  @Test
  void theInitScriptPublishesToTheFileRepositoryWithAUri() throws IOException {
    Repo repo = TestRepos.fake(temp.resolve("repo"), "0.12.0");
    Path work = Files.createDirectories(temp.resolve("work dir"));

    String script = SimulatedRelease.create(repo, work, "1.2.3").initScript();

    assertThat(script)
        .contains("name = \"Eval\"")
        .contains("uri(\"" + work.resolve("repo").toUri() + "\")")
        .contains("maven-publish");
  }
}
