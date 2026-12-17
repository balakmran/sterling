package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.Schemas;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Checks that what Sterling and the agent plugin's scripts wrote meets the published schemas, so a
 * change to an output that the skills read can't go unnoticed. A file the run didn't produce is not
 * a failure; the other checks say whether it should have.
 */
final class OutputSchemas {
  private OutputSchemas() {}

  /** {@code stlInfo --json}: every project's line. */
  static void stlInfo(GradeContext context, Checks checks, StlInfo info) {
    if (info.isEmpty()) {
      return;
    }
    Schemas schemas = Schemas.of(context.repo());
    List<String> errors =
        info.lines().stream()
            .flatMap(line -> schemas.errors(Schemas.STL_INFO, line).stream())
            .toList();
    checks.check(
        "stlInfo --json meets " + Schemas.STL_INFO, errors.isEmpty(), String.join("; ", errors));
  }

  /** The script output that {@code Coverage.java} printed. */
  static void coverage(GradeContext context, Checks checks, String module, String json) {
    List<String> errors = Schemas.of(context.repo()).errors(Schemas.COVERAGE, json);
    checks.check(
        module + ": Coverage.java's output meets " + Schemas.COVERAGE,
        errors.isEmpty(),
        String.join("; ", errors));
  }

  /**
   * The files the build and the scripts write into the project, when they are there: {@code
   * outcomes.json} and {@code cves.json} under {@code build/sterling-agent/}, and each module's
   * findings file.
   */
  static void files(GradeContext context, Checks checks, StlInfo info) throws IOException {
    Path project = context.project();
    Map<String, String> files = new LinkedHashMap<>();
    files.put("build/sterling-agent/outcomes.json", Schemas.OUTCOMES);
    files.put("build/sterling-agent/cves.json", Schemas.CVES);
    files.put("build/sterling/findings.json", Schemas.FINDINGS);
    for (JsonNode module : info.projects()) {
      if (module.path("findings").isString() && module.path("projectDir").isString()) {
        String dir = module.path("projectDir").asString("");
        String path = (dir.equals(".") ? "" : dir + "/") + module.path("findings").asString("");
        files.put(path, Schemas.FINDINGS);
      }
    }
    Schemas schemas = Schemas.of(context.repo());
    for (Map.Entry<String, String> entry : files.entrySet()) {
      Path file = project.resolve(entry.getKey());
      if (Files.isRegularFile(file)) {
        List<String> errors = schemas.errors(entry.getValue(), Files.readString(file));
        checks.check(
            entry.getKey() + " meets " + entry.getValue(),
            errors.isEmpty(),
            String.join("; ", errors));
      }
    }
  }
}
