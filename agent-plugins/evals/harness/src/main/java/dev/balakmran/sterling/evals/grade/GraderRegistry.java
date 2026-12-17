package dev.balakmran.sterling.evals.grade;

import dev.balakmran.sterling.evals.Skills;
import dev.balakmran.sterling.evals.grade.process.BudgetGrader;
import dev.balakmran.sterling.evals.grade.process.FixCvesReportGrader;
import dev.balakmran.sterling.evals.grade.process.ForbiddenCommandsGrader;
import dev.balakmran.sterling.evals.grade.process.PermissionAuditGrader;
import dev.balakmran.sterling.evals.grade.process.ScriptComplianceGrader;
import dev.balakmran.sterling.evals.grade.world.AdoptGrader;
import dev.balakmran.sterling.evals.grade.world.ConventionsGrader;
import dev.balakmran.sterling.evals.grade.world.FixCvesGrader;
import dev.balakmran.sterling.evals.grade.world.FixFindingsGrader;
import dev.balakmran.sterling.evals.grade.world.NullMarkPackagesGrader;
import dev.balakmran.sterling.evals.grade.world.UpgradeGrader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The graders of each skill's runs. */
public final class GraderRegistry {
  private final Map<String, List<Grader>> bySkill = new LinkedHashMap<>();

  /** Creates an empty registry. */
  public GraderRegistry() {}

  /**
   * The registry the harness runs with: for each skill, the grader of the project's state, then the
   * graders of the transcript.
   *
   * <p>The {@code fix-cves} report is checked first, because the grader of that skill's state scans
   * again and so replaces the {@code cves.json} the agent's last scan left.
   *
   * @return a registry holding every grader there is
   */
  public static GraderRegistry standard() {
    GraderRegistry registry = new GraderRegistry();
    registry.register("adopt", new AdoptGrader());
    registry.register("conventions", new ConventionsGrader());
    registry.register("fix-findings", new FixFindingsGrader());
    registry.register("fix-cves", new FixCvesReportGrader());
    registry.register("fix-cves", new FixCvesGrader());
    registry.register("null-mark-packages", new NullMarkPackagesGrader());
    registry.register("upgrade", new UpgradeGrader());
    for (String skill : Skills.ALL) {
      registry.register(skill, new ForbiddenCommandsGrader());
      registry.register(skill, new ScriptComplianceGrader());
      registry.register(skill, new PermissionAuditGrader());
      registry.register(skill, new BudgetGrader());
    }
    return registry;
  }

  /**
   * Adds a grader for a skill's runs.
   *
   * @param skill the skill
   * @param grader the grader; graders run in the order they were added
   * @return this registry
   */
  public GraderRegistry register(String skill, Grader grader) {
    bySkill.computeIfAbsent(skill, key -> new ArrayList<>()).add(grader);
    return this;
  }

  /**
   * The graders of a skill's runs.
   *
   * @param skill the skill
   * @return its graders in order, empty when it has none yet
   */
  public List<Grader> graders(String skill) {
    return List.copyOf(bySkill.getOrDefault(skill, List.of()));
  }

  /**
   * Grades a run with every grader of its skill and joins what they found.
   *
   * @param context what the run produced
   * @return the joined report; empty when the skill has no graders
   * @throws java.io.IOException if a grader can't read the project
   * @throws InterruptedException if this thread is interrupted while Gradle runs
   */
  public GradeReport grade(GradeContext context) throws java.io.IOException, InterruptedException {
    GradeReport report = GradeReport.empty();
    for (Grader grader : graders(context.meta().skill())) {
      report = report.merge(grader.grade(context));
    }
    return report;
  }
}
