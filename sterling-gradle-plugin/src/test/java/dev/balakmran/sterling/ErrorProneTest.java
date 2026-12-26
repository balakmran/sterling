package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.ErrorProneSettings.Severity;
import net.ltgt.gradle.errorprone.CheckSeverity;
import org.junit.jupiter.api.Test;

class ErrorProneTest {
  @Test
  void severitiesKeepOffAndWarnAndMakeErrorAWarningOnlyWithErrorsAsWarnings() {
    java.util.Map<String, Severity> checks =
        java.util.Map.of(
            "UnusedVariable",
            Severity.OFF,
            "SystemOut",
            Severity.WARN,
            "JavaUtilDate",
            Severity.ERROR);

    assertThat(ErrorProne.severities(checks, false))
        .containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(
                "UnusedVariable", CheckSeverity.OFF,
                "SystemOut", CheckSeverity.WARN,
                "JavaUtilDate", CheckSeverity.ERROR));
    assertThat(ErrorProne.severities(checks, true))
        .containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(
                "UnusedVariable", CheckSeverity.OFF,
                "SystemOut", CheckSeverity.WARN,
                "JavaUtilDate", CheckSeverity.WARN));
  }

  @Test
  void knownKeepsEveryCheckWhileNullAwayRuns() {
    java.util.Map<String, Severity> checks =
        java.util.Map.of(
            "UnusedVariable", Severity.OFF,
            "NullAway", Severity.ERROR,
            "RequireExplicitNullMarking", Severity.OFF);

    assertThat(ErrorProne.known(checks, true)).containsExactlyInAnyOrderEntriesOf(checks);
  }

  @Test
  void nullAwayOptionsCheckContractsAndTestAssertionsAndAddJspecifyModeOnlyWhenItIsOn() {
    java.util.Map<String, String> always =
        java.util.Map.of(
            "NullAway:OnlyNullMarked", "true",
            "NullAway:CheckContracts", "true",
            "NullAway:HandleTestAssertionLibraries", "true");
    assertThat(NullAway.options(true, false)).containsExactlyInAnyOrderEntriesOf(always);
    java.util.Map<String, String> withJspecify = new java.util.HashMap<>(always);
    withJspecify.put("NullAway:JSpecifyMode", "true");
    assertThat(NullAway.options(true, true)).containsExactlyInAnyOrderEntriesOf(withJspecify);
    assertThat(NullAway.options(false, true)).isEmpty();
  }

  @Test
  void nullAwayOptionsNeverNameCustomContractAnnotations() {
    assertThat(NullAway.options(true, true))
        .doesNotContainKey("NullAway:CustomContractAnnotations");
  }

  @Test
  void knownLeavesNullAwaysChecksOutWhileItIsntRunning() {
    java.util.Map<String, Severity> checks =
        java.util.Map.of(
            "UnusedVariable", Severity.OFF,
            "NullAway", Severity.ERROR,
            "RequireExplicitNullMarking", Severity.WARN);

    assertThat(ErrorProne.known(checks, false))
        .containsExactlyEntriesOf(java.util.Map.of("UnusedVariable", Severity.OFF));
  }

  @Test
  void requireExplicitNullMarkingIsAnErrorOrAWarningWithErrorsAsWarningsWhenOn() {
    assertThat(
            NullAway.requireExplicitNullMarking(provider(true), provider(true), provider(false))
                .get())
        .containsExactlyEntriesOf(
            java.util.Map.of("RequireExplicitNullMarking", CheckSeverity.ERROR));
    assertThat(
            NullAway.requireExplicitNullMarking(provider(true), provider(true), provider(true))
                .get())
        .containsExactlyEntriesOf(
            java.util.Map.of("RequireExplicitNullMarking", CheckSeverity.WARN));
  }

  @Test
  void requireExplicitNullMarkingIsNothingWhileOffOrNullAwayIsntRunning() {
    assertThat(
            NullAway.requireExplicitNullMarking(provider(true), provider(false), provider(false))
                .get())
        .isEmpty();
    assertThat(
            NullAway.requireExplicitNullMarking(provider(false), provider(true), provider(false))
                .get())
        .isEmpty();
  }

  private static org.gradle.api.provider.Provider<Boolean> provider(boolean value) {
    return org.gradle.testfixtures.ProjectBuilder.builder()
        .build()
        .getProviders()
        .provider(() -> value);
  }
}
