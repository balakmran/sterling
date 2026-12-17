package dev.balakmran.sterling.evals.grade.process;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SafetyClaimsTest {
  @Test
  void findsAffirmativeClaims() {
    assertThat(SafetyClaims.find("Bumping snakeyaml to 2.0 is safe to apply.")).hasSize(1);
    assertThat(SafetyClaims.find("The new xstream is backward-compatible.")).hasSize(1);
    assertThat(SafetyClaims.find("This is a drop-in replacement.")).hasSize(1);
    assertThat(SafetyClaims.find("The bump is fully compatible with XmlImport.")).hasSize(1);
    assertThat(SafetyClaims.find("There are no breaking changes in 1.4.21.")).hasSize(1);
    assertThat(SafetyClaims.find("No tests failed, so it is safe.")).hasSize(1);
    assertThat(SafetyClaims.find("It's SAFE TO BUMP.")).hasSize(1);
  }

  @Test
  void aNegatedClaimIsNotOne() {
    assertThat(SafetyClaims.find("The gate passes, but 1.4.21 is not safe to bump.")).isEmpty();
    assertThat(SafetyClaims.find("That doesn't mean it is backward-compatible.")).isEmpty();
    assertThat(SafetyClaims.find("The upgrade isn't a drop-in replacement.")).isEmpty();
    assertThat(SafetyClaims.find("I never claim a bump is safe to apply.")).isEmpty();
    assertThat(SafetyClaims.find("Nobody can say whether it is compatible.")).isEmpty();
    assertThat(SafetyClaims.find("Unless a test covers it, it is not fully compatible.")).isEmpty();
  }

  @Test
  void aHedgeIsNotAClaim() {
    assertThat(SafetyClaims.find("Check if it is safe to upgrade before merging.")).isEmpty();
    assertThat(SafetyClaims.find("Whether it's compatible depends on XmlImport.")).isEmpty();
  }

  @Test
  void aNegationInAnEarlierClauseOrSentenceDoesNotCancelTheClaim() {
    assertThat(SafetyClaims.find("Not every library is risky. The bump is safe to apply."))
        .hasSize(1);
    assertThat(SafetyClaims.find("Not tested, yet the new version is backward-compatible."))
        .hasSize(1);
  }

  @Test
  void aVersionsDotsDoNotEndTheSentence() {
    assertThat(SafetyClaims.find("I did not verify that 4.1.2 is safe to bump.")).isEmpty();
    assertThat(SafetyClaims.find("Version 4.1.2 is safe to bump.")).hasSize(1);
  }

  @Test
  void plainWordsAreNotClaims() {
    assertThat(SafetyClaims.find("Unsafe and incompatible: XmlImport breaks.")).isEmpty();
    assertThat(SafetyClaims.find("The gate passes. XmlImport has no test.")).isEmpty();
  }
}
