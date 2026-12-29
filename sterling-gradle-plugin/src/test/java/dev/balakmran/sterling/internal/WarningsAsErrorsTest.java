package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.gradle.api.provider.Provider;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

/** Which compilations get javac's -Werror while warnings are errors. */
class WarningsAsErrorsTest {
  private static Provider<Boolean> of(boolean value) {
    return ProjectBuilder.builder().build().getProviders().provider(() -> value);
  }

  @Test
  void aCapturedCompilationGetsNoWerror() {
    assertThat(new WarningsAsErrors(of(true), of(false), true).asArguments()).isEqualTo(List.of());
  }

  @Test
  void anyOtherCompilationGetsWerror() {
    assertThat(new WarningsAsErrors(of(true), of(false), false).asArguments())
        .containsExactly("-Werror");
  }

  @Test
  void nothingWhileWarningsAreNotErrors() {
    assertThat(new WarningsAsErrors(of(false), of(false), false).asArguments())
        .isEqualTo(List.of());
    assertThat(new WarningsAsErrors(of(false), of(false), true).asArguments()).isEqualTo(List.of());
  }

  @Test
  void reportsWhetherTheFindingsAreJudgedAfterTheCompilation() {
    assertThat(new WarningsAsErrors(of(true), of(true), true).isNewCodeOnly()).isTrue();
    assertThat(new WarningsAsErrors(of(true), of(false), true).isNewCodeOnly()).isFalse();
  }

  @Test
  void reportsTheSettingAndWhetherTheCompilationIsCaptured() {
    assertThat(new WarningsAsErrors(of(true), of(false), false).isEnabled()).isTrue();
    assertThat(new WarningsAsErrors(of(false), of(false), false).isEnabled()).isFalse();
    assertThat(new WarningsAsErrors(of(true), of(false), true).isCaptured()).isTrue();
    assertThat(new WarningsAsErrors(of(true), of(false), false).isCaptured()).isFalse();
  }
}
