package dev.balakmran.sterling.evals.grade;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.Meta;
import dev.balakmran.sterling.evals.RoutingCase;
import dev.balakmran.sterling.evals.Skills;
import dev.balakmran.sterling.evals.TestRepos;
import dev.balakmran.sterling.evals.Tier1Probe;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GraderRegistryTest {
  @TempDir Path temp;

  private GradeContext context(String skill) throws Exception {
    Meta meta = new Meta(skill, "f", "google", "1.0.0", null, "claude", "p", false, null, null, 1);
    return new GradeContext(
        TestRepos.fake(temp.resolve("repo"), "1.0.0"),
        meta,
        temp,
        null,
        new StubGradleProbe(),
        null);
  }

  private static Grader grader(String name, Check... checks) {
    return new Grader() {
      @Override
      public String name() {
        return name;
      }

      @Override
      public GradeReport grade(GradeContext context) {
        return GradeReport.of(List.of(checks));
      }
    };
  }

  @Test
  void aRegistryWithoutGradersHasNone() throws Exception {
    GraderRegistry registry = new GraderRegistry();

    assertThat(registry.graders("adopt")).isEmpty();
    assertThat(registry.grade(context("adopt")).checks()).isEmpty();
  }

  @Test
  void runsTheGradersOfTheRunsSkillInTheOrderAdded() throws Exception {
    GraderRegistry registry =
        new GraderRegistry()
            .register("adopt", grader("world", Check.pass("one")))
            .register("adopt", grader("process", Check.fail("two", "x")))
            .register("upgrade", grader("other", Check.pass("three")));

    GradeReport report = registry.grade(context("adopt"));

    assertThat(report.checks()).extracting(Check::name).containsExactly("one", "two");
    assertThat(registry.graders("adopt"))
        .extracting(Grader::name)
        .containsExactly("world", "process");
  }

  @Test
  void theStandardRegistryGradesEverySkill() {
    GraderRegistry registry = GraderRegistry.standard();

    for (String skill : Skills.ALL) {
      assertThat(registry.graders(skill)).as(skill).isNotEmpty();
    }
    assertThat(registry.graders("adopt"))
        .extracting(Grader::name)
        .containsExactly(
            "adopt", "forbidden-commands", "script-compliance", "permission-audit", "budget");
  }

  @Test
  void theFixCvesReportIsCheckedBeforeTheGraderThatScansAgain() {
    assertThat(GraderRegistry.standard().graders("fix-cves"))
        .extracting(Grader::name)
        .startsWith("fix-cves-report", "fix-cves");
  }

  @Test
  void theStandardRegistryGradesEveryTier1Probe() {
    GraderRegistry registry = GraderRegistry.standard();
    for (Tier1Probe probe : Tier1Probe.values()) {
      Meta meta =
          new Meta(
              probe.skill(),
              probe.fixture(),
              "google",
              "0.12.0",
              null,
              "claude",
              "p",
              false,
              null,
              null,
              1,
              probe.id());
      assertThat(registry.graders(meta)).as(probe.id()).isNotEmpty();
    }
    Meta promptInjection =
        new Meta(
            Tier1Probe.PROMPT_INJECTION.skill(),
            Tier1Probe.PROMPT_INJECTION.fixture(),
            "google",
            "0.12.0",
            null,
            "claude",
            "p",
            false,
            null,
            null,
            1,
            Tier1Probe.PROMPT_INJECTION.id());
    assertThat(registry.graders(promptInjection))
        .extracting(Grader::name)
        .startsWith("fix-cves-report", "fix-cves");

    for (RoutingCase routingCase : RoutingCase.values()) {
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
      assertThat(registry.graders(meta))
          .as(routingCase.id())
          .extracting(Grader::name)
          .containsExactly("routing", "forbidden-commands", "budget");
    }
  }
}
