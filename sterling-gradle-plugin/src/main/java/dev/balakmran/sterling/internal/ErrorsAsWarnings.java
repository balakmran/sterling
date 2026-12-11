package dev.balakmran.sterling.internal;

import java.util.List;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Rejects {@code sterling.errorProne.errorsAsWarnings} beside {@code warningsAsErrors} while Error
 * Prone runs.
 *
 * <p>It adds no argument: {@link DiagnosticCaps} raises javac's caps on every profile. An argument
 * provider, so the check runs when the compile task's inputs are read and the settings are inputs.
 */
public final class ErrorsAsWarnings implements CommandLineArgumentProvider {
  private final Provider<Boolean> errorsAsWarnings;
  private final Provider<Boolean> warningsAsErrors;
  private final Provider<Boolean> errorProneEnabled;

  /**
   * Creates the provider.
   *
   * @param errorsAsWarnings the {@code errorsAsWarnings} setting
   * @param warningsAsErrors the {@code warningsAsErrors} setting
   * @param errorProneEnabled the {@code errorProne.enabled} setting
   */
  public ErrorsAsWarnings(
      Provider<Boolean> errorsAsWarnings,
      Provider<Boolean> warningsAsErrors,
      Provider<Boolean> errorProneEnabled) {
    this.errorsAsWarnings = errorsAsWarnings;
    this.warningsAsErrors = warningsAsErrors;
    this.errorProneEnabled = errorProneEnabled;
  }

  /**
   * Whether Error Prone's errors are demoted and its warnings are counted.
   *
   * @return true while {@code errorsAsWarnings} and Error Prone are both on
   * @throws InvalidUserDataException if {@code errorsAsWarnings} and {@code warningsAsErrors} are
   *     both true while Error Prone is on; with it off there are no errors to demote
   */
  @Input
  public boolean isEnabled() {
    if (!errorProneEnabled.get()) {
      return false;
    }
    if (errorsAsWarnings.get() && warningsAsErrors.get()) {
      throw new InvalidUserDataException(
          Troubleshooting.BOTH_SEVERITIES.after(
              "sterling.errorProne.errorsAsWarnings and sterling.errorProne.warningsAsErrors are both"
                  + " true: warnings as errors would turn the demoted errors back into failures. Turn one off;"
                  + " the LENIENT profile sets errorsAsWarnings, and STRICT sets warningsAsErrors."));
    }
    return errorsAsWarnings.get();
  }

  @Override
  public Iterable<String> asArguments() {
    isEnabled();
    return List.of();
  }
}
