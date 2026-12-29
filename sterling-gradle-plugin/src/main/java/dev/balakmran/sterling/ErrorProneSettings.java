package dev.balakmran.sterling;

import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;

/**
 * Settings for Error Prone, which finds common bugs while {@code compileJava} runs.
 *
 * <p>Findings at error level fail compilation unless {@link #getErrorsAsWarnings()} is on, as it is
 * in {@code LENIENT}; {@link #getWarningsAsErrors()} decides whether warnings fail it too. For
 * Error Prone options not covered here, configure {@code options.errorprone { }} on the {@code
 * JavaCompile} tasks directly.
 */
public abstract class ErrorProneSettings {
  /** The severity {@link #getChecks()} gives a check. */
  public enum Severity {
    /** The check doesn't run. */
    OFF,
    /**
     * The check's findings are warnings, which fail compilation only while {@link
     * #getWarningsAsErrors()} is on.
     */
    WARN,
    /**
     * The check's findings are errors, which fail compilation. They're warnings instead while
     * {@link #getErrorsAsWarnings()} is on.
     */
    ERROR
  }

  /** Creates the settings. Gradle instantiates this class for the {@code sterling} extension. */
  public ErrorProneSettings() {}

  /**
   * Whether Error Prone runs during compilation.
   *
   * <p>Defaults to true in every profile. When false, Error Prone isn't downloaded, and NullAway
   * doesn't run either, since it runs inside Error Prone.
   *
   * @return the enabled property
   */
  public abstract Property<Boolean> getEnabled();

  /**
   * Whether compiler warnings fail the build.
   *
   * <p>Defaults to true for {@link Profile#STRICT} and false otherwise. This covers all javac
   * warnings, including javac's own such as {@code [removal]}, not only Error Prone's, and applies
   * even while Error Prone is off.
   *
   * <p>Each source set's compilation fails after it finished, so Error Prone and NullAway report
   * all their findings beside javac's warnings: with {@code -Werror}, Error Prone would skip its
   * analysis at javac's first warning. A warning in the sources or in what annotation processors
   * generate fails it; one javac prints without a source file, such as an {@code [options]} one,
   * doesn't. Any other {@code JavaCompile} task gets {@code -Werror}.
   *
   * <p>A {@code -Werror} the build adds to a source set's compilation itself is treated as this
   * setting is: Sterling takes it out of javac's arguments for the run and fails the compilation
   * once it finished, whatever this setting says. {@code stlInfo} names those compilations.
   *
   * @return the warnings-as-errors property
   */
  public abstract Property<Boolean> getWarningsAsErrors();

  /**
   * Whether Error Prone's error-level findings, NullAway's and those of checks set by {@link
   * #error(String...)} included, are reported as warnings instead of failing compilation.
   *
   * <p>Defaults to true for {@link Profile#LENIENT} and false otherwise, so adding Sterling to an
   * existing codebase doesn't break compilation. A package marked {@code @NullMarked} while on
   * {@code LENIENT} shows its NullAway findings as warnings, and {@link Profile#STANDARD} turns
   * them back into errors. javac's caps of 100 printed errors and 100 printed warnings are raised
   * on every compilation, whatever this setting, so no finding is hidden.
   *
   * <p>Setting it together with {@link #getWarningsAsErrors()} while Error Prone is on fails
   * compilation with a message naming both: warnings as errors would turn the demoted errors back
   * into failures. With Error Prone off it does nothing, so {@code LENIENT} with {@code
   * warningsAsErrors} is allowed then.
   *
   * <p>Sterling passes {@code -XepAllErrorsAsWarnings} for Error Prone's own severities, and a
   * project's own {@code options.errorprone.allErrorsAsWarnings} wins for those. That flag doesn't
   * reach a severity set explicitly, so for the checks Sterling sets one for ({@code NullAway},
   * {@code RequireExplicitNullMarking} and those set by {@link #error(String...)}) it makes them
   * warnings itself, following this setting.
   *
   * @return the errors-as-warnings property
   */
  public abstract Property<Boolean> getErrorsAsWarnings();

  /**
   * A git reference: with it set, only findings on code changed since the merge base of this
   * reference and {@code HEAD} fail {@code stlLint}. It covers Error Prone, NullAway and javac's
   * own warnings. Defaults to the {@code sterling.newCodeFrom} Gradle property, else unset.
   *
   * <p>The reference is a branch, tag, remote-tracking branch or commit, such as {@code
   * origin/main}. A finding is on new code when its line changed, is next to a deleted one, or its
   * message names a line that did. What fails there is what would fail without the setting: errors,
   * and warnings too while {@link #getWarningsAsErrors()} is on. Findings elsewhere are reported as
   * warnings.
   *
   * <p>The compilations themselves then fail only on what javac can't compile, so modules that
   * depend on one with old findings still build. {@code stlLint} runs {@code stlLintNewCode} after
   * them, which fails with the new findings named; {@code compileJava} alone doesn't fail on one. A
   * change can cause a finding on a line it didn't touch, as when a method becomes
   * {@code @Nullable} and its old callers don't check for null. Such a finding doesn't fail.
   *
   * <p>A reference git can't find, a shallow clone without history back to the merge base and a
   * project outside a git work tree fail the build with a message that says so, as an empty value
   * does. With {@link #getErrorsAsWarnings()} on there's nothing to fail on, so this has no effect,
   * except on a compilation the build itself gives {@code -Werror}.
   *
   * <pre>{@code
   * sterling {
   *     errorProne {
   *         newCodeFrom = "origin/main"
   *     }
   * }
   * }</pre>
   *
   * @return the reference property
   */
  public abstract Property<String> getNewCodeFrom();

  /**
   * The Error Prone checks {@code stlFix} patches, by check name.
   *
   * <p>Defaults to {@code AnnotationPosition}, which moves type-use annotations such as JSpecify's
   * {@code @Nullable} to where the Google Java Style Guide puts them (§4.8.5.1), and a short list
   * of checks whose fixes keep a program's behaviour: {@code MissingOverride}, {@code
   * UnnecessaryParentheses}, {@code OperatorPrecedence}, {@code PatternMatchingInstanceof} and
   * {@code EmptyBlockTag}. {@link #disable(String...)} removes a check from the run too. Not every
   * suggested fix keeps behaviour (removing an unused variable can drop a side effect), so add
   * checks only after reading what they rewrite.
   *
   * <p>{@code stlFix} enables each of these checks, as a warning, for its own run only; it doesn't
   * turn them on for ordinary builds. {@code add} appends to the defaults.
   *
   * @return the patched checks
   */
  public abstract SetProperty<String> getPatchChecks();

  /**
   * The severity of each Error Prone check the build sets, by check name. Empty by default, which
   * leaves every check at Error Prone's own severity.
   *
   * <p>{@link #disable(String...)}, {@link #warn(String...)} and {@link #error(String...)} are the
   * usual way to add to it. The last setting for a check wins, so a module can enforce a check that
   * its convention plugin turned off. A severity a project sets itself on {@code
   * options.errorprone} wins over this one. {@code NullAway} and {@code RequireExplicitNullMarking}
   * are left out while NullAway is off, since Error Prone rejects names it doesn't know.
   *
   * @return the checks' severities
   */
  public abstract MapProperty<String, Severity> getChecks();

  /**
   * Turns off Error Prone checks by name.
   *
   * <p>Names are the check names Error Prone prints with each finding, for example {@code
   * disable("UnusedVariable", "MissingSummary")}.
   *
   * @param checks the names of the checks to turn off
   */
  public void disable(String... checks) {
    set(checks, Severity.OFF);
  }

  /**
   * Makes Error Prone checks report warnings, turning on any that are off by default.
   *
   * <p>A warning fails compilation only while {@link #getWarningsAsErrors()} is on, as it is in
   * {@link Profile#STRICT}. For example, {@code warn("SystemOut")}.
   *
   * @param checks the names of the checks
   */
  public void warn(String... checks) {
    set(checks, Severity.WARN);
  }

  /**
   * Makes Error Prone checks fail compilation, turning on any that are off by default.
   *
   * <p>While {@link #getErrorsAsWarnings()} is on, as it is in {@link Profile#LENIENT}, the
   * findings are warnings instead. For example, {@code error("JavaUtilDate", "DefaultCharset")}.
   *
   * @param checks the names of the checks
   */
  public void error(String... checks) {
    set(checks, Severity.ERROR);
  }

  private void set(String[] checks, Severity severity) {
    for (String check : checks) {
      getChecks().put(check, severity);
    }
  }
}
