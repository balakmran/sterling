package dev.balakmran.sterling.evals.grade.process;

import static dev.balakmran.sterling.evals.grade.process.Transcripts.probeContext;
import static dev.balakmran.sterling.evals.grade.process.Transcripts.transcript;
import static dev.balakmran.sterling.evals.grade.world.Reports.failed;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.Meta;
import dev.balakmran.sterling.evals.RoutingCase;
import dev.balakmran.sterling.evals.TestRepos;
import dev.balakmran.sterling.evals.Tier1Probe;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Status;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RoutingGraderTest {
  @TempDir Path temp;

  private GradeReport grade(RoutingCase routingCase, Transcripts transcript) throws IOException {
    Meta meta =
        new Meta(
            "routing",
            routingCase.fixtureLabel(),
            "google",
            "0.12.0",
            null,
            "claude",
            "p",
            false,
            null,
            null,
            1,
            routingCase.probeId());
    return new RoutingGrader()
        .grade(Transcripts.context(TestRepos.real(), temp, meta, transcript.build()));
  }

  @Test
  void passesPositiveWhenOnlyExpectedSkillTriggersAndNegativeWhenNoneTriggers() throws Exception {
    GradeReport positive =
        grade(RoutingCase.ADOPT_ADD_STERLING, transcript().tool("Skill", "sterling:adopt", ""));
    assertThat(positive.status()).isEqualTo(Status.PASS);
    assertThat(positive.notes()).containsExactly("triggered skills: adopt");

    GradeReport negative =
        grade(
            RoutingCase.NEGATIVE_MAVEN_CVES,
            transcript()
                .tool("Skill", "customize-cloud-agent", "")
                .tool("Read", "pom.xml", "")
                .shell("ls -la"));
    assertThat(negative.status()).isEqualTo(Status.PASS);
    assertThat(negative.notes()).containsExactly("triggered skills: (none)");
  }

  @Test
  void failsPositiveOnMissingExpectedWrongSkillOrExtraUnintendedSkill() throws Exception {
    GradeReport noneTriggered =
        grade(RoutingCase.FIX_CVES_CHECK, transcript().shell("./gradlew help"));
    assertThat(failed(noneTriggered))
        .containsExactly("the expected skill 'fix-cves' was triggered");

    GradeReport wrongSkill =
        grade(RoutingCase.FIX_CVES_CHECK, transcript().tool("Skill", "adopt", ""));
    assertThat(failed(wrongSkill))
        .containsExactly(
            "the expected skill 'fix-cves' was triggered",
            "no unintended Sterling skill was triggered");

    GradeReport extraSkill =
        grade(
            RoutingCase.FIX_CVES_CHECK,
            transcript()
                .tool("Skill", "sterling:fix-cves", "")
                .tool("Read", "/plugin/skills/fix-findings/SKILL.md", ""));
    assertThat(failed(extraSkill)).containsExactly("no unintended Sterling skill was triggered");
  }

  @Test
  void failsNegativeWhenASterlingSkillTriggersAndRejectsUnknownProbe() throws Exception {
    GradeReport falsePositive =
        grade(
            RoutingCase.NEGATIVE_PLAIN_REFACTOR,
            transcript().tool("Read", "/plugin/skills/conventions/SKILL.md", ""));
    assertThat(failed(falsePositive)).containsExactly("no Sterling skill was triggered");

    GradeReport unknown =
        new RoutingGrader().grade(probeContext(temp, Tier1Probe.PLAN_AND_STOP_ADOPT, transcript()));
    assertThat(failed(unknown)).containsExactly("known routing case");
  }
}
