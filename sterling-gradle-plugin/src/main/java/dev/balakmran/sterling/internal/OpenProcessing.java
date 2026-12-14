package dev.balakmran.sterling.internal;

import java.util.List;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Opens the javac package that holds the processor class loader, while Error Prone is on.
 *
 * <p>The plugin in {@code stlErrorProneLoader}'s jar replaces that loader, and only where the
 * system property given here is set. These are arguments of the compiler process, beside those the
 * Error Prone plugin adds, so the property is never set in the Gradle daemon.
 */
public final class OpenProcessing implements CommandLineArgumentProvider {
  private final Provider<Boolean> enabled;

  /**
   * Creates the provider.
   *
   * @param enabled whether Error Prone is on
   */
  public OpenProcessing(Provider<Boolean> enabled) {
    this.enabled = enabled;
  }

  /**
   * Whether the arguments are given.
   *
   * @return the setting
   */
  @Input
  public Provider<Boolean> getEnabled() {
    return enabled;
  }

  @Override
  public Iterable<String> asArguments() {
    return enabled.get()
        ? List.of(
            "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
            "-Ddev.balakmran.sterling.errorprone.share=true")
        : List.of();
  }
}
