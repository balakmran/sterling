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
 *
 * <p>The project may give it in {@code options.compilerArgs} or from one of {@code
 * options.compilerArgumentProviders}; each such provider is wrapped in one that leaves it out.
 */
final class OwnWerror {
  static final String WERROR = "-Werror";

  private OwnWerror() {}

  /**
   * Takes {@code -Werror} out of a compilation's arguments, and out of what its argument providers
   * add.
   *
   * @param options the compilation's options
   * @return whether it had {@code -Werror}
   */
  static boolean remove(CompileOptions options) {
    boolean removed = false;
    List<CommandLineArgumentProvider> providers = options.getCompilerArgumentProviders();
    for (int i = 0; i < providers.size(); i++) {
      CommandLineArgumentProvider provider = providers.get(i);
      if (!sterlings(provider) && adds(provider)) {
        providers.set(i, new Filtered(provider));
        removed = true;
      }
    }
    List<String> given = options.getCompilerArgs();
    if (given.contains(WERROR)) {
      // A new list, as the project's may be immutable; mutable, as an action that runs after
      // this one may add to it.
      List<String> without = new ArrayList<>(given);
      without.removeIf(WERROR::equals);
      options.setCompilerArgs(without);
      providers.add(new Removed());
      removed = true;
    }
    return removed;
  }

  /**
   * Puts back the {@code -Werror} that {@link #remove} took out, if it took one.
   *
   * @param options the compilation's options
   */
  static void restore(CompileOptions options) {
    List<CommandLineArgumentProvider> providers = options.getCompilerArgumentProviders();
    providers.replaceAll(
        provider -> provider instanceof Filtered filtered ? filtered.provider : provider);
    if (providers.removeIf(provider -> provider instanceof Removed)) {
      List<String> given = new ArrayList<>(options.getCompilerArgs());
      given.add(WERROR);
      options.setCompilerArgs(given);
    }
  }

  /**
   * Whether a compilation's own arguments have {@code -Werror}, in {@code compilerArgs} or from an
   * argument provider, or had it before {@link #remove} took it out in this build.
   *
   * <p>For {@code stlInfo}, which asks while the build is configured. Sterling's own providers are
   * skipped, and a provider that can't answer yet, such as one that reads another task's output,
   * counts as giving no {@code -Werror}.
   *
   * @param options the compilation's options
   * @return true when the project gives it {@code -Werror}
   */
  static boolean given(CompileOptions options) {
    if (options.getCompilerArgs().contains(WERROR)) {
      return true;
    }
    for (CommandLineArgumentProvider provider : options.getCompilerArgumentProviders()) {
      if (provider instanceof Removed || provider instanceof Filtered) {
        return true;
      }
      if (!sterlings(provider) && answersWithWerror(provider)) {
        return true;
      }
    }
    return false;
  }

  private static boolean answersWithWerror(CommandLineArgumentProvider provider) {
    try {
      return adds(provider);
    } catch (RuntimeException e) {
      // Not before its task runs, so not yet known: stlInfo only reports.
      return false;
    }
  }

  private static boolean adds(CommandLineArgumentProvider provider) {
    for (String argument : provider.asArguments()) {
      if (WERROR.equals(argument)) {
        return true;
      }
    }
    return false;
  }

  // Sterling's providers never add the project's -Werror, and ErrorsAsWarnings throws on a
  // setting stlInfo has to show.
  private static boolean sterlings(CommandLineArgumentProvider provider) {
    return provider instanceof WarningsAsErrors
        || provider instanceof ErrorsAsWarnings
        || provider instanceof DiagnosticCaps
        || provider instanceof NoWarn;
  }

  /** Marks a compilation whose {@code -Werror} is out of its compiler arguments; adds none. */
  private static final class Removed implements CommandLineArgumentProvider {
    @Override
    public Iterable<String> asArguments() {
      return List.of();
    }
  }

  /** A project's argument provider, without the {@code -Werror} it adds. */
  private static final class Filtered implements CommandLineArgumentProvider {
    private final CommandLineArgumentProvider provider;

    Filtered(CommandLineArgumentProvider provider) {
      this.provider = provider;
    }

    @Override
    public Iterable<String> asArguments() {
      List<String> arguments = new ArrayList<>();
      for (String argument : provider.asArguments()) {
        if (!WERROR.equals(argument)) {
          arguments.add(argument);
        }
      }
      return arguments;
    }
  }
}
