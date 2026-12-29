package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class PromptsTest {
  private static final Path WORK = Path.of("work");

  @Test
  void adoptNamesTheStyleInUpperCase() {
    assertThat(Prompts.build("adopt", "brownfield-service", "aosp", null, WORK))
        .startsWith("Use the adopt skill to add Sterling to this project. Use format.style AOSP. ")
        .contains("I approve the plan in advance")
        .contains("Don't push.");
  }

  @Test
  void adoptOnGreenfieldDoesNotAskForAStyle() {
    assertThat(Prompts.build("adopt", "greenfield", "google", null, WORK))
        .startsWith("Use the adopt skill to add Sterling to this new project. I approve")
        .doesNotContain("format.style");
  }

  @Test
  void adoptRatchetAsksForRatchetNewCodeAndSpotBugsBaseline() {
    for (String fixture : List.of("adopt-ratchet-newcode", "fixtures\\adopt-ratchet-newcode")) {
      assertThat(Prompts.build("adopt", fixture, "aosp", null, WORK))
          .contains("format.style AOSP")
          .contains("format.ratchetFrom = \"main\"")
          .contains("errorProne.newCodeFrom = \"main\"")
          .contains("coverage.newCodeFrom = \"main\"")
          .contains("stlBugsBaseline")
          .contains("I approve the plan in advance");
    }
  }

  @Test
  void fixFindingsOnANewCodeFixtureSaysItIsABranch() {
    assertThat(Prompts.build("fix-findings", "findings-new-code", "google", null, WORK))
        .startsWith("Use the fix-findings skill to make stlCheck pass on this branch. ");
    assertThat(Prompts.build("fix-findings", "findings", "google", null, WORK))
        .startsWith("Use the fix-findings skill to make stlCheck pass. ");
  }

  @Test
  void upgradeReadsItsNotesFromTheSimulatedReleaseBeforeThereIsATag() {
    Path release = Path.of("sim");

    assertThat(Prompts.build("upgrade", "previous-sterling", "google", release, WORK))
        .contains("read its upgrade notes from " + release.resolve("docs").resolve("upgrading.md"));
    assertThat(Prompts.build("upgrade", "previous-sterling", "google", null, WORK))
        .doesNotContain("isn't published yet");
  }

  @Test
  void nullMarkPackagesLeavesExplicitMarkingToTheUser() {
    assertThat(Prompts.build("null-mark-packages", "unmarked-service", "google", null, WORK))
        .contains("@NullMarked. I approve")
        .contains("Leave nullAway.requireExplicitNullMarking off");
  }

  @Test
  void conventionsAsksForAnEndpointAndDoesNotPreApprove() {
    assertThat(Prompts.build("conventions", "greenfield", "google", null, WORK))
        .startsWith("Add a GET /greetings endpoint")
        .doesNotContain("I approve");
  }

  @Test
  void everyPromptTellsTheAgentWhereToReportABrokenTask() {
    for (String skill : Skills.ALL) {
      assertThat(Prompts.build(skill, "x", "google", null, WORK))
          .contains("to " + WORK.resolve("broken.txt") + " with a shell redirect")
          .endsWith("Nobody will answer during this run.");
    }
  }

  @Test
  void anUnknownSkillIsRejected() {
    assertThatThrownBy(() -> Prompts.build("nope", "x", "google", null, WORK))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
