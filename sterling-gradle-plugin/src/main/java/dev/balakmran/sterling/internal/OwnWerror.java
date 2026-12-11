package dev.balakmran.sterling.internal;

import java.util.ArrayList;
import java.util.List;
import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Takes a compilation's own {@code -Werror} out of javac's arguments for one run, and puts it back.
 *
 * <p>javac's {@code -Werror} fails a compilation at its first warning: Error Prone then skips its
 * analysis, so it neither reports its findings nor, for {@code stlFix}, patches any source, and
 * {@code -nowarn} doesn't silence every warning. {@link CompileFindings.Start} takes it out, and
 * {@link CompileFindings.Finish} enforces it on the warnings, then puts it back for what reads the
 * arguments later in the build. The task's inputs, read before either runs, still carry it. A
 * compilation that fails doesn't run {@code Finish}, so its {@code -Werror} stays out for the rest
 * of that build.
 */
final class OwnWerror {
  static final String WERROR = "-Werror";

  private OwnWerror() {}

  /**
   * Takes {@code -Werror} out of a compilation's arguments.
   *
   * @param options the compilation's options
   * @return whether it had {@code -Werror}
   */
  static boolean remove(CompileOptions options) {
    List<String> given = options.getCompilerArgs();
    if (!given.contains(WERROR)) {
      return false;
    }
    // A new list: the project's may be immutable.
    options.setCompilerArgs(given.stream().filter(argument -> !argument.equals(WERROR)).toList());
    options.getCompilerArgumentProviders().add(new Removed());
    return true;
  }

  /**
   * Puts back the {@code -Werror} that {@link #remove} took out, if it took one.
   *
   * @param options the compilation's options
   */
  static void restore(CompileOptions options) {
    if (options.getCompilerArgumentProviders().removeIf(provider -> provider instanceof Removed)) {
      List<String> given = new ArrayList<>(options.getCompilerArgs());
      given.add(WERROR);
      options.setCompilerArgs(given);
    }
  }

  /** Marks a compilation whose {@code -Werror} is out of its compiler arguments; adds none. */
  private static final class Removed implements CommandLineArgumentProvider {
    @Override
    public Iterable<String> asArguments() {
      return List.of();
    }
  }
}
