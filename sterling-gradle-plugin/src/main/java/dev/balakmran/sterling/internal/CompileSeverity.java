package dev.balakmran.sterling.internal;

import java.util.List;

/**
 * Tells which compile warnings the settings make failures, for a compilation whose errors were
 * demoted because {@code errorProne.newCodeFrom} is set.
 *
 * <p>Such a compilation prints Error Prone's errors as warnings ({@link DemotedErrors}), and
 * nothing in its output tells them from the real ones. The severity flags the compilation would
 * have had decide, starting from each check's own severity ({@link Rules#errorByDefault}).
 *
 * @param warningsAsErrors the {@code errorProne.warningsAsErrors} setting
 * @param flags the compilation's own severity flags, in the order Error Prone gets them
 */
public record CompileSeverity(boolean warningsAsErrors, List<String> flags) {
  /** The start of a flag for one check: {@code -Xep:<check>[:<severity>]}. */
  public static final String CHECK = "-Xep:";

  /** Error Prone's flag that reports every error as a warning. */
  public static final String ALL_ERRORS_AS_WARNINGS = "-XepAllErrorsAsWarnings";

  /** Error Prone's flag that turns on every check that's off by default, as a warning. */
  public static final String ALL_DISABLED_CHECKS_AS_WARNINGS = "-XepAllDisabledChecksAsWarnings";

  /**
   * Copies the flags.
   *
   * @param warningsAsErrors the {@code errorProne.warningsAsErrors} setting
   * @param flags the compilation's own severity flags
   */
  public CompileSeverity {
    flags = List.copyOf(flags);
  }

  /**
   * Whether a finding would fail the gate without {@code newCodeFrom}.
   *
   * @param finding a finding as the compilation printed it
   * @param ownWerror whether the project gives the compilation {@code -Werror} itself
   * @return true for an error, and for a warning the settings make one
   */
  boolean fails(FileFinding finding, boolean ownWerror) {
    if (finding.severity().equals("error") || warningsAsErrors || ownWerror) {
      return true;
    }
    String rule = finding.rule();
    return rule != null && !finding.tool().equals("javac") && isError(rule);
  }

  /**
   * Whether a finding could fail the gate while {@code errorProne.errorsAsWarnings} is on: only
   * through {@code -Werror}, or a check a flag names and leaves an error.
   *
   * @param ownWerror whether the project gives the compilation {@code -Werror} itself
   * @return true if one could
   */
  boolean canFail(boolean ownWerror) {
    return warningsAsErrors
        || ownWerror
        || flags.stream()
            .filter(flag -> flag.startsWith(CHECK))
            .anyMatch(flag -> isError(check(flag)));
  }

  /**
   * Whether the flags leave a check an error.
   *
   * @param check the check's name
   * @return true when it's an error; one Sterling doesn't know is unless a flag says otherwise
   */
  boolean isError(String check) {
    boolean error = Rules.errorByDefault(check);
    for (String flag : flags) {
      if (flag.equals(ALL_ERRORS_AS_WARNINGS)
          || (flag.equals(ALL_DISABLED_CHECKS_AS_WARNINGS) && Rules.offByDefault(check))) {
        error = false;
      } else if (flag.startsWith(CHECK) && check(flag).equals(check)) {
        String severity = flag.substring(CHECK.length() + check.length());
        // Without a severity, the flag brings back the check's own.
        error = severity.isEmpty() ? Rules.errorByDefault(check) : severity.equals(":ERROR");
      }
    }
    return error;
  }

  /**
   * The check a flag is about.
   *
   * @param flag a flag that starts with {@link #CHECK}
   * @return the check's name
   */
  static String check(String flag) {
    int end = flag.indexOf(':', CHECK.length());
    return flag.substring(CHECK.length(), end < 0 ? flag.length() : end);
  }
}
