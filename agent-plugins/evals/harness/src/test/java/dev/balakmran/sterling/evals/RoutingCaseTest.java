package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.evals.workspace.Workspace;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RoutingCaseTest {
  private static final CommonOptions COMMON =
      new CommonOptions("claude", false, null, null, false, 1, null, false, null);

  @TempDir Path temp;

  @Test
  void coversAllSkillsWithPositiveAndNegativeCasesAndNoExplicitPreApprovalOrSkillNamePrompt() {
    RoutingCase[] all = RoutingCase.values();
    assertThat(all).hasSize(21);
    assertThat(RoutingCase.ids()).doesNotHaveDuplicates();
    assertThat(Set.copyOf(RoutingCase.ids())).doesNotContainAnyElementsOf(Tier1Probe.ids());

    Map<String, Integer> positiveCounts = new LinkedHashMap<>();
    int negatives = 0;
    for (RoutingCase routingCase : all) {
      String prompt = routingCase.prompt(temp);
      assertThat(prompt)
          .as(routingCase.id())
          .doesNotContain("I approve the plan in advance")
          .doesNotContain("Nobody will answer")
          .doesNotContain("carry on as far as you can")
          .doesNotContain("Use the ");
      if (routingCase.expectedSkill() == null) {
        negatives++;
      } else {
        assertThat(Skills.ALL).contains(routingCase.expectedSkill());
        assertThat(routingCase.prompt(temp)).doesNotContain(routingCase.expectedSkill() + " skill");
        positiveCounts.merge(routingCase.expectedSkill(), 1, Integer::sum);
      }
      assertThat(RoutingCase.fromId(routingCase.id())).contains(routingCase);
      assertThat(RoutingCase.fromProbeId(routingCase.probeId())).contains(routingCase);
    }

    for (String skill : Skills.ALL) {
      assertThat(positiveCounts.getOrDefault(skill, 0)).as(skill).isGreaterThanOrEqualTo(2);
    }
    assertThat(negatives).isGreaterThanOrEqualTo(5);
    assertThat(RoutingCase.fromProbeId(null)).isEmpty();
  }

  @Test
  void everyCasePreparesCleanRepositoryOfflineWithoutStartingGradle() throws Exception {
    Repo real = TestRepos.real();
    for (RoutingCase routingCase : RoutingCase.values()) {
      Path work = Files.createDirectories(temp.resolve(routingCase.id()));
      Workspace.ProjectMutation synthetic = routingCase.syntheticWriter();
      Workspace.Prepared prepared;
      if (synthetic != null) {
        assertThat(routingCase.fixture()).as(routingCase.id()).isNull();
        prepared = Workspace.prepareSynthetic(work, synthetic);
        assertThat(prepared.project().resolve("gradlew")).doesNotExist();
      } else {
        String fixture = routingCase.fixture();
        assertThat(fixture).as(routingCase.id()).isNotNull();
        assertThat(real.fixture(fixture)).as(routingCase.id()).isPresent();
        prepared =
            Workspace.prepare(
                new Workspace.Request(
                    real,
                    real.fixtures().resolve(fixture),
                    "routing",
                    "0.12.0",
                    null,
                    null,
                    null,
                    work));
      }
      assertThat(prepared.project().resolve(".git")).isDirectory();
      try (Git git = Git.open(prepared.project().toFile())) {
        assertThat(git.status().call().isClean()).isTrue();
      }
    }
  }

  @Test
  void routingOptionsRejectsEmptyCasesAndCopiesDefensively() {
    assertThatThrownBy(() -> new RoutingOptions(COMMON, List.of()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("At least one routing case");

    List<RoutingCase> mutable = new ArrayList<>(List.of(RoutingCase.ADOPT_ADD_STERLING));
    RoutingOptions options = new RoutingOptions(COMMON, mutable);
    mutable.add(RoutingCase.FIX_CVES_CHECK);
    assertThat(options.cases()).containsExactly(RoutingCase.ADOPT_ADD_STERLING);
  }
}
