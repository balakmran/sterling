package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.Provider;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

/** The conflict check for errorsAsWarnings, and javac's caps. */
class ErrorsAsWarningsTest {
  private static Provider<Boolean> of(boolean value) {
    return ProjectBuilder.builder().build().getProviders().provider(() -> value);
  }

  private static ErrorsAsWarnings provider(boolean errors, boolean warnings, boolean enabled) {
    return new ErrorsAsWarnings(of(errors), of(warnings), of(enabled));
  }

  @Test
  void addsNoArgumentWhileOn() {
    assertThat(provider(true, false, true).asArguments()).isEqualTo(List.of());
  }

  @Test
  void javacCapsAreRaisedForWarningsAndErrors() {
    assertThat(new DiagnosticCaps().asArguments())
        .containsExactly(
            "-Xmaxwarns",
            String.valueOf(DiagnosticCaps.MAX),
            "-Xmaxerrs",
            String.valueOf(DiagnosticCaps.MAX));
  }

  @Test
  void addsNothingWhenOffOrWhenErrorProneIsOff() {
    assertThat(provider(false, false, true).asArguments()).isEqualTo(List.of());
    assertThat(provider(true, false, false).asArguments()).isEqualTo(List.of());
  }

  @Test
  void allowsWarningsAsErrorsBesideErrorsAsWarningsWhileErrorProneIsOff() {
    assertThat(provider(true, true, false).asArguments()).isEqualTo(List.of());
  }

  @Test
  void rejectsErrorsAsWarningsWithWarningsAsErrors() {
    assertThatThrownBy(() -> provider(true, true, true).asArguments())
        .isInstanceOf(InvalidUserDataException.class)
        .hasMessageContaining("errorsAsWarnings")
        .hasMessageContaining("warningsAsErrors");
  }

  @Test
  void isEnabledOnlyWhileErrorsAsWarningsAndErrorProneAreBothOn() {
    assertThat(provider(true, false, true).isEnabled()).isTrue();
    assertThat(provider(false, false, true).isEnabled()).isFalse();
    assertThat(provider(false, true, true).isEnabled()).isFalse();
    assertThat(provider(true, false, false).isEnabled()).isFalse();
    assertThat(provider(false, false, false).isEnabled()).isFalse();
    assertThat(provider(true, true, false).isEnabled()).isFalse();
  }
}
