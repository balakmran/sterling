package dev.balakmran.sterling.evals.score;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.TestRepos;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScorecardTest {
  @TempDir Path temp;

  @Test
  void aRunsNameIsSkillFixtureAndProfileMadeSafeAsADirectoryName() {
    assertThat(Scorecard.runName("adopt", "brownfield-service", null))
        .isEqualTo("adopt-brownfield-service");
    assertThat(Scorecard.runName("fix-findings", "unsupported/gradle-8", "strict"))
        .isEqualTo("fix-findings-unsupported-gradle-8-strict");
    assertThat(Scorecard.runName("adopt", "/tmp/some dir/", null)).isEqualTo("adopt--tmp-some-dir");
  }

  @Test
  void aScorecardsDirectoryIsTheStartTimeAndTheCommit() {
    assertThat(Scorecard.directory(temp, LocalDateTime.of(2026, 12, 16, 9, 5, 7), "abc1234"))
        .isEqualTo(temp.resolve("20261216-090507-abc1234"));
    assertThat(Scorecard.trialDirectory(temp, "adopt-x", 2))
        .isEqualTo(temp.resolve("adopt-x/trial-2"));
  }

  @Test
  void aCheckoutWithoutGitHasNoSha() throws Exception {
    assertThat(Scorecard.shortSha(TestRepos.fake(temp.resolve("repo"), "0.12.0")))
        .isEqualTo("nogit");
  }

  @Test
  void collectCopiesTheFilesThatExistAndLeavesTheProjectBehind() throws Exception {
    Path work = temp.resolve("work");
    TestRepos.write(work.resolve("meta.json"), "{}");
    TestRepos.write(work.resolve("verify.txt"), "ok");
    TestRepos.write(work.resolve("project/build.gradle.kts"), "plugins {}");
    Path trial = temp.resolve("results/adopt-x/trial-1");

    Scorecard.collect(work, trial);

    try (var files = Files.list(trial)) {
      assertThat(files.map(file -> file.getFileName().toString()))
          .containsExactlyInAnyOrder("meta.json", "verify.txt");
    }
  }

  @Test
  void collectKeepsWhatCopilotAndCodexWriteBesideTheTranscript() throws Exception {
    Path work = temp.resolve("work");
    TestRepos.write(work.resolve("transcript.jsonl"), "{}");
    TestRepos.write(work.resolve("copilot-usage.json"), "{}");
    TestRepos.write(work.resolve("codex-last-message.txt"), "done");
    TestRepos.write(work.resolve("codex-home/auth.json"), "secret");
    Path trial = temp.resolve("results/adopt-x/trial-1");

    Scorecard.collect(work, trial);

    try (var files = Files.list(trial)) {
      assertThat(files.map(file -> file.getFileName().toString()))
          .containsExactlyInAnyOrder(
              "transcript.jsonl", "copilot-usage.json", "codex-last-message.txt");
    }
  }
}
