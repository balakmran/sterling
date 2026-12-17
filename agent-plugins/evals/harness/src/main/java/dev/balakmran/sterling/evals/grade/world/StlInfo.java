package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.grade.GradeContext;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What {@code stlInfo --json} printed: one JSON object per project, the root's first. */
record StlInfo(List<String> lines, List<JsonNode> projects) {
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  /**
   * Asks the project's build.
   *
   * @param context the run
   * @return its Sterling configuration, empty when Gradle failed or Sterling isn't applied
   */
  static StlInfo read(GradeContext context) throws IOException, InterruptedException {
    return parse(context.probe().stlInfo(context.project()));
  }

  /** The projects of already printed lines; a line that isn't JSON is left out. */
  static StlInfo parse(List<String> lines) {
    List<String> kept = new ArrayList<>();
    List<JsonNode> projects = new ArrayList<>();
    for (String line : lines) {
      try {
        JsonNode node = MAPPER.readTree(line);
        if (node.isObject()) {
          kept.add(line);
          projects.add(node);
        }
      } catch (JacksonException e) {
        // A line of something else the build printed.
      }
    }
    return new StlInfo(List.copyOf(kept), List.copyOf(projects));
  }

  boolean isEmpty() {
    return projects.isEmpty();
  }

  /** The root project's object. */
  JsonNode first() {
    return projects.get(0);
  }
}
