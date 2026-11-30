package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import net.ltgt.gradle.errorprone.CheckSeverity;
import org.junit.jupiter.api.Test;

class ErrorProneTest {
  @Test
  void generatedPathsMatchBuildGeneratedWithEitherSeparator() {
    assertThat("/home/ci/app/build/generated/sources/openapi/Api.java")
        .matches(ErrorProne.GENERATED_PATHS);
    assertThat("C:\\work\\app\\build\\generated\\aotSources\\App__BeanDefinitions.java")
        .matches(ErrorProne.GENERATED_PATHS);
    assertThat("/home/ci/app/module/build/generated/ap/Mapper_Impl.java")
        .matches(ErrorProne.GENERATED_PATHS);
  }

  @Test
  void generatedPathsLeaveOrdinarySourcesAlone() {
    assertThat("/home/ci/app/src/main/java/app/App.java").doesNotMatch(ErrorProne.GENERATED_PATHS);
    assertThat("/home/ci/app/src/main/java/app/generated/Config.java")
        .doesNotMatch(ErrorProne.GENERATED_PATHS);
    assertThat("/home/ci/rebuild/generated/App.java").doesNotMatch(ErrorProne.GENERATED_PATHS);
  }

  @Test
  void offTurnsEachNamedCheckOff() {
    assertThat(ErrorProne.off(Set.of("UnusedVariable", "NullAway"), true))
        .containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of("UnusedVariable", CheckSeverity.OFF, "NullAway", CheckSeverity.OFF));
  }

  @Test
  void nullAwayOptionsCheckContractsTestAssertionsRestrictiveAnnotationsAndJspecifyModeWhenOn() {
    java.util.Map<String, String> always =
        java.util.Map.of(
            "NullAway:OnlyNullMarked", "true",
            "NullAway:CheckContracts", "true",
            "NullAway:HandleTestAssertionLibraries", "true",
            "NullAway:AcknowledgeRestrictiveAnnotations", "true");
    assertThat(NullAway.options(true, false)).containsExactlyInAnyOrderEntriesOf(always);
    java.util.Map<String, String> withJspecify = new java.util.HashMap<>(always);
    withJspecify.put("NullAway:JSpecifyMode", "true");
    assertThat(NullAway.options(true, true)).containsExactlyInAnyOrderEntriesOf(withJspecify);
    assertThat(NullAway.options(false, true)).isEmpty();
  }

  @Test
  void nullAwayOptionsKeepTheirOrderWithRestrictiveAnnotationsBeforeJspecifyMode() {
    assertThat(NullAway.options(true, true).keySet())
        .containsExactly(
            "NullAway:OnlyNullMarked",
            "NullAway:CheckContracts",
            "NullAway:HandleTestAssertionLibraries",
            "NullAway:AcknowledgeRestrictiveAnnotations",
            "NullAway:JSpecifyMode");
  }

  @Test
  void nullAwayOptionsNeverNameCustomContractAnnotations() {
    assertThat(NullAway.options(true, true))
        .doesNotContainKey("NullAway:CustomContractAnnotations");
  }

  @Test
  void offLeavesNullAwayOutWhileItIsntRunning() {
    assertThat(ErrorProne.off(Set.of("UnusedVariable", "NullAway"), false))
        .containsExactlyEntriesOf(java.util.Map.of("UnusedVariable", CheckSeverity.OFF));
  }

  @Test
  void offLeavesRequireExplicitNullMarkingOutWhileNullAwayIsntRunning() {
    assertThat(ErrorProne.off(Set.of("UnusedVariable", "RequireExplicitNullMarking"), false))
        .containsExactlyEntriesOf(java.util.Map.of("UnusedVariable", CheckSeverity.OFF));
  }

  @Test
  void offKeepsRequireExplicitNullMarkingWhileNullAwayRuns() {
    assertThat(ErrorProne.off(Set.of("RequireExplicitNullMarking"), true))
        .containsExactlyEntriesOf(
            java.util.Map.of("RequireExplicitNullMarking", CheckSeverity.OFF));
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
