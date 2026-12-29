package dev.balakmran.sterling.internal;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Makes Error Prone report every error as a warning in a compilation {@code stlLintNewCode} judges.
 *
 * <p>An Error Prone argument provider, whose flags come after the compilation's own severities:
 * they override those, and leave them as the project set them for {@link CompileSeverity} to read.
 */
public final class DemotedErrors implements CommandLineArgumentProvider {
  private final Provider<Boolean> judgedLater;
  private final Provider<List<String>> severityFlags;

  /**
   * Creates the provider.
   *
   * @param judgedLater whether {@code stlLintNewCode} judges the compilation's findings
   * @param severityFlags the compilation's own severity flags, which are inputs already
   */
  public DemotedErrors(Provider<Boolean> judgedLater, Provider<List<String>> severityFlags) {
    this.judgedLater = judgedLater;
    this.severityFlags = severityFlags;
  }

  /**
   * Whether errors are demoted.
   *
   * @return true while {@code stlLintNewCode} judges the compilation's findings
   */
  @Input
  public boolean isJudgedLater() {
    return judgedLater.get();
  }

  @Override
  public Iterable<String> asArguments() {
    return isJudgedLater() ? arguments(severityFlags.get()) : List.of();
  }

  /**
   * The flags that demote what the given ones make an error.
   *
   * @param severityFlags the compilation's own severity flags
   * @return the flags to add after them
   */
  static List<String> arguments(List<String> severityFlags) {
    CompileSeverity severity = new CompileSeverity(false, severityFlags);
    Set<String> errors = new LinkedHashSet<>();
    for (String flag : severityFlags) {
      if (flag.startsWith(CompileSeverity.CHECK)) {
        String check = CompileSeverity.check(flag);
        if (severity.isError(check)) {
          errors.add(CompileSeverity.CHECK + check + ":WARN");
        }
      }
    }
    // Each by name too: before 2.54, the flag for all of them doesn't reach a severity set by name.
    List<String> arguments = new ArrayList<>(errors);
    arguments.add(CompileSeverity.ALL_ERRORS_AS_WARNINGS);
    return arguments;
  }
}
