package dev.balakmran.sterling.evals.score;

import static dev.balakmran.sterling.evals.score.Summaries.run;
import static dev.balakmran.sterling.evals.score.Summaries.summary;
import static dev.balakmran.sterling.evals.score.Summaries.trial;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.UsageException;
import dev.balakmran.sterling.evals.grade.Check;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SummaryTest {
  @TempDir Path temp;

  private static Summary sample() {
    return summary(
        run(
            "adopt-brownfield-service",
            trial(1, 12, 61_000, 0.5, Check.pass("builds"), Check.pass("formats")),
            trial(2, 14, 70_000, null, Check.fail("builds", "red"), Check.pass("formats")),
            trial(3, 16, 80_000, 0.7, Check.pass("builds"), Check.blocked("hook", "no"))));
  }

  @Test
  void roundTripsThroughJson() throws Exception {
    Summary summary = sample();
    Path file = temp.resolve("summary.json");
    Json.write(file, summary);

    assertThat(Summary.read(file)).isEqualTo(summary);
    assertThat(file)
        .content()
        .contains("\"schemaVersion\" : 1")
        .contains("\"passAtK\" : true")
        .contains("\"passAllK\" : false")
        .contains("\"costUsd\" : null");
  }

  @Test
  void anotherSchemaVersionIsRefused() throws Exception {
    Path file = temp.resolve("summary.json");
    Files.writeString(file, "{\"schemaVersion\": 2}");

    assertThatThrownBy(() -> Summary.read(file))
        .isInstanceOf(UsageException.class)
        .hasMessageContaining("schemaVersion 2");
  }

  @Test
  void markdownListsRunsChecksAndBlockedTrialsApart() {
    List<String> lines = SummaryMarkdown.render(sample());

    String text = String.join("\n", lines);
    assertThat(text)
        .contains("Sterling 0.12.0, git abc1234, agent claude, model default")
        .contains("| adopt-brownfield-service | 3 | yes | no | 1 | 1 | 1 | 12/14/16 |")
        .contains("| builds | 2/3 | 67% | flaky |")
        .contains("## Environment blocked");
    assertThat(lines).contains("- adopt-brownfield-service, trial 3: hook");
  }

  @Test
  void markdownOmitsTheBlockedSectionWhenNothingWasBlocked() {
    String text =
        String.join(
            "\n",
            SummaryMarkdown.render(
                summary(run("r", trial(1, Check.pass("a")), trial(2, Check.pass("a"))))));

    assertThat(text).doesNotContain("Environment blocked");
  }
}
