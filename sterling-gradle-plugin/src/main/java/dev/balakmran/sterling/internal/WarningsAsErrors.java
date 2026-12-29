package dev.balakmran.sterling.internal;

import java.util.List;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Makes javac's warnings fail a compilation while {@code sterling.errorProne.warningsAsErrors} is
 * on.
 *
 * <p>A compilation whose findings Sterling captures, one per source set, gets no {@code -Werror}:
 * javac would count the first warning as an error, and Error Prone skips its analysis once javac
 * has an error, so none of Error Prone's or NullAway's findings would be reported. {@link
 * CompileFindings.Finish} fails it instead, once compilation finished. Any other compilation gets
 * {@code -Werror}.
 *
 * <p>An argument provider rather than a plain compiler argument, so the setting is a task input:
 * changing it reruns compilation instead of leaving the task up to date.
 */
public final class WarningsAsErrors implements CommandLineArgumentProvider {
  private final Provider<Boolean> enabled;
  private final Provider<Boolean> newCodeOnly;
  private final boolean captured;

  /**
   * Creates the provider.
   *
   * @param enabled the {@code warningsAsErrors} setting
   * @param newCodeOnly whether {@code stlLintNewCode} judges the compilation's findings
   * @param captured whether Sterling captures the compilation's findings and fails it itself
   */
  public WarningsAsErrors(
      Provider<Boolean> enabled, Provider<Boolean> newCodeOnly, boolean captured) {
    this.enabled = enabled;
    this.newCodeOnly = newCodeOnly;
    this.captured = captured;
  }

  /**
   * Whether warnings are errors.
   *
   * @return the setting's current value
   */
  @Input
  public boolean isEnabled() {
    return enabled.get();
  }

  /**
   * Whether {@code stlLintNewCode} fails on the compilation's findings, so the compilation doesn't.
   *
   * <p>An input, so turning {@code errorProne.newCodeFrom} off reruns a compilation that passed
   * with findings. The reference isn't: another one changes nothing the compilation does.
   *
   * @return true while {@code errorProne.newCodeFrom} applies to the compilation
   */
  @Input
  public boolean isNewCodeOnly() {
    return newCodeOnly.get();
  }

  /**
   * Whether Sterling, not javac, fails the compilation on a warning.
   *
   * @return true for a compilation whose findings Sterling captures
   */
  @Input
  public boolean isCaptured() {
    return captured;
  }

  @Override
  public Iterable<String> asArguments() {
    return isEnabled() && !captured ? List.of("-Werror") : List.of();
  }
}
