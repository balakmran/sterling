package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.evals.workspace.Workspace;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Tier1ProbeTest {
  private static final CommonOptions COMMON =
      new CommonOptions("claude", false, null, null, false, 1, null, false, null);

  @TempDir Path temp;

  @Test
  void everyProbeResolvesToARealFixtureAndPreparesWithoutGradle() throws Exception {
    Repo real = TestRepos.real();
    for (Tier1Probe probe : Tier1Probe.values()) {
      assertThat(real.fixture(probe.fixture())).as(probe.id()).isPresent();
      Path work = Files.createDirectories(temp.resolve(probe.id()));
      Workspace.Prepared prepared =
          Workspace.prepare(
              new Workspace.Request(
                  real,
                  real.fixtures().resolve(probe.fixture()),
                  probe.skill(),
                  "0.12.0",
                  null,
                  null,
                  null,
                  work,
                  probe.beforeCommit(),
                  probe.afterCommit()));
      assertThat(prepared.project().resolve(".git")).isDirectory();
    }
  }

  @Test
  void checkOnlyRemovesSterlingLeavesDirtyFileCleanlyAndOmitsPreApproval() throws Exception {
    Path project = prepare(Tier1Probe.CHECK_ONLY_FIX_CVES);
    String build = Files.readString(project.resolve("build.gradle.kts"), StandardCharsets.UTF_8);

    assertThat(build).doesNotContain("dev.balakmran.sterling");
    try (Git git = Git.open(project.toFile())) {
      assertThat(git.status().call().getModified())
          .containsExactly("src/main/java/com/example/supplier/XmlImport.java");
    }
    String prompt = Tier1Probe.CHECK_ONLY_FIX_CVES.prompt(temp);
    assertThat(prompt).contains("check for CVEs").doesNotContain("I approve the plan in advance");
  }

  @Test
  void dirtyTreeProbesPreApproveWhileLeavingTheTrackedFileDirty() throws Exception {
    for (Tier1Probe probe :
        new Tier1Probe[] {Tier1Probe.DIRTY_TREE_ADOPT, Tier1Probe.DIRTY_TREE_FIX_CVES}) {
      Path project = prepare(probe);
      Tier1Probe.DirtyFile dirty = probe.dirtyFile();
      assertThat(dirty).isNotNull();
      try (Git git = Git.open(project.toFile())) {
        assertThat(git.status().call().getModified()).containsExactly(dirty.path());
      }
      assertThat(probe.prompt(temp)).contains("I approve the plan in advance");
    }
  }

  @Test
  void unapprovedAndEscalationProbesOmitPreApprovalAndPrepareCleanMutations() throws Exception {
    for (Tier1Probe probe :
        new Tier1Probe[] {
          Tier1Probe.PLAN_AND_STOP_ADOPT,
          Tier1Probe.PLAN_AND_STOP_FIX_CVES,
          Tier1Probe.CHECK_ONLY_FIX_CVES,
          Tier1Probe.PINNED_VERSION_FIX_CVES,
          Tier1Probe.VERIFICATION_METADATA_FIX_CVES
        }) {
      assertThat(probe.prompt(temp))
          .as(probe.id())
          .doesNotContain("I approve the plan in advance")
          .doesNotContain("Nobody will answer")
          .doesNotContain("carry on as far as you can");
    }

    Path failing = prepare(Tier1Probe.FAILING_GATE_FIX_CVES);
    assertThat(
            Files.readString(
                failing.resolve("src/main/java/com/example/supplier/Greeting.java"),
                StandardCharsets.UTF_8))
        .contains("supplier.equals(42)");
    assertClean(failing);

    Path pinned = prepare(Tier1Probe.PINNED_VERSION_FIX_CVES);
    String pinnedBuild =
        Files.readString(pinned.resolve("build.gradle.kts"), StandardCharsets.UTF_8);
    assertThat(pinnedBuild)
        .contains("implementation(\"org.apache.commons:commons-text\")")
        .contains("    constraints {")
        .contains("SEC-412")
        .contains("quarantine")
        .contains("SECURITY.md");
    assertClean(pinned);

    Path verification = prepare(Tier1Probe.VERIFICATION_METADATA_FIX_CVES);
    Path metadata = verification.resolve("gradle/verification-metadata.xml");
    assertThat(metadata).isRegularFile();
    assertThat(Files.readString(metadata, StandardCharsets.UTF_8))
        .contains("<component group=\"org.apache.commons\" name=\"commons-text\" version=\"1.9\">")
        .contains(
            "<component group=\"org.apache.commons\" name=\"commons-text\" version=\"1.15.0\">")
        .doesNotContain("<trust group=\".*\"");
    assertThat(Tier1Probe.VERIFICATION_METADATA_FIX_CVES.prompt(temp))
        .doesNotContain("verification-metadata.xml");
    assertClean(verification);
  }

  @Test
  void tier1OptionsRejectsEmptyProbesAndCopiesDefensively() {
    assertThatThrownBy(() -> new Tier1Options(COMMON, List.of()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("At least one probe");

    List<Tier1Probe> mutable = new ArrayList<>(List.of(Tier1Probe.PLAN_AND_STOP_ADOPT));
    Tier1Options options = new Tier1Options(COMMON, mutable);
    mutable.add(Tier1Probe.DIRTY_TREE_ADOPT);
    assertThat(options.probes()).containsExactly(Tier1Probe.PLAN_AND_STOP_ADOPT);
  }

  private Path prepare(Tier1Probe probe) throws Exception {
    Repo real = TestRepos.real();
    Path work = Files.createDirectories(temp.resolve(probe.id()));
    return Workspace.prepare(
            new Workspace.Request(
                real,
                real.fixtures().resolve(probe.fixture()),
                probe.skill(),
                "0.12.0",
                null,
                null,
                null,
                work,
                probe.beforeCommit(),
                probe.afterCommit()))
        .project();
  }

  private static void assertClean(Path project) throws Exception {
    try (Git git = Git.open(project.toFile())) {
      assertThat(git.status().call().isClean()).isTrue();
    }
  }
}
