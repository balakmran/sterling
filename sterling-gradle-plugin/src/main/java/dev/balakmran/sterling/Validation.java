package dev.balakmran.sterling;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.Provider;

/** Checks on setting values that can only run once the build script has set them. */
final class Validation {
  private Validation() {}

  /**
   * Wraps a percentage so reading it fails when it's outside 0 to 100.
   *
   * <p>There's no {@code afterEvaluate}, so validation happens when the value is read: when {@code
   * stlInfo} runs or the coverage verification is configured.
   *
   * @param value the setting's value
   * @param setting the setting's path under {@code sterling}, such as {@code coverage.instruction},
   *     used in the error message
   * @return the same value, checked when read
   */
  static Provider<Integer> percent(Provider<Integer> value, String setting) {
    return value.map(v -> {
      if (v < 0 || v > 100) {
        throw new InvalidUserDataException(
            "sterling." + setting + " must be between 0 and 100 (was " + v + ").");
      }
      return v;
    });
  }

  /**
   * Wraps an optional string so reading it fails when it's set but empty.
   *
   * @param value the setting's value, possibly unset
   * @param setting the setting's path under {@code sterling}, such as {@code format.ratchetFrom},
   *     used in the error message
   * @return the same value, checked when read
   */
  static Provider<String> notEmpty(Provider<String> value, String setting) {
    return notEmpty(value, setting, "Leave it unset to turn it off.");
  }

  /**
   * Wraps an optional string so reading it fails when it's set but empty, with advice that fits a
   * setting leaving it unset doesn't turn off.
   *
   * @param value the setting's value, possibly unset
   * @param setting the setting's path under {@code sterling}, used in the error message
   * @param toTurnOff the sentence that says how to turn the setting off
   * @return the same value, checked when read
   */
  static Provider<String> notEmpty(Provider<String> value, String setting, String toTurnOff) {
    return value.map(v -> {
      if (v.isBlank()) {
        throw new InvalidUserDataException(
            "sterling." + setting + " must not be empty. " + toTurnOff);
      }
      return v;
    });
  }
}
