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
    assertThat(new WarningsAsErrors(of(true), true).asArguments()).isEqualTo(List.of());
  }

  @Test
  void anyOtherCompilationGetsWerror() {
    assertThat(new WarningsAsErrors(of(true), false).asArguments()).containsExactly("-Werror");
  }

  @Test
  void nothingWhileWarningsAreNotErrors() {
    assertThat(new WarningsAsErrors(of(false), false).asArguments()).isEqualTo(List.of());
    assertThat(new WarningsAsErrors(of(false), true).asArguments()).isEqualTo(List.of());
  }

  @Test
  void reportsTheSettingAndWhetherTheCompilationIsCaptured() {
    assertThat(new WarningsAsErrors(of(true), false).isEnabled()).isTrue();
    assertThat(new WarningsAsErrors(of(false), false).isEnabled()).isFalse();
    assertThat(new WarningsAsErrors(of(true), true).isCaptured()).isTrue();
    assertThat(new WarningsAsErrors(of(true), false).isCaptured()).isFalse();
  }
}
