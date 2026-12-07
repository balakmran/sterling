package dev.balakmran.sterling.internal;

import java.util.List;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Raises javac's caps on printed warnings and errors, 100 each by default.
 *
 * <p>The findings file holds what javac prints, so a cap would cut it short; a brownfield codebase
 * on {@code LENIENT} prints thousands of warnings.
 */
public final class DiagnosticCaps implements CommandLineArgumentProvider {
  /** The cap passed to javac as {@code -Xmaxwarns} and {@code -Xmaxerrs}. */
  public static final int MAX = 10_000;

  /** Creates the provider. */
  public DiagnosticCaps() {}

  @Override
  public Iterable<String> asArguments() {
    return List.of("-Xmaxwarns", String.valueOf(MAX), "-Xmaxerrs", String.valueOf(MAX));
  }
}
