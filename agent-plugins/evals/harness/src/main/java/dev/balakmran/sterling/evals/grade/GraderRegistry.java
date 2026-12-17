package dev.balakmran.sterling.evals.grade;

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
   * The registry the harness runs with.
   *
   * @return a registry holding every grader there is
   */
  public static GraderRegistry standard() {
    return new GraderRegistry();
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
