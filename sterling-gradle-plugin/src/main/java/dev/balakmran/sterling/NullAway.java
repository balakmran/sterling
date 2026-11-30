package dev.balakmran.sterling;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.ltgt.gradle.errorprone.CheckSeverity;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSetContainer;

/**
 * NullAway's part of the Error Prone setup: its jar, JSpecify's annotations, and its options.
 *
 * <p>NullAway runs as an Error Prone check, so it's only active while both {@code
 * errorProne.enabled} and {@code nullAway.enabled} are on. {@link ErrorProne} applies the check
 * settings in the right order; this class holds what they contain.
 */
final class NullAway {
  static final String CHECK = "NullAway";

  /** Error Prone's check, shipped in NullAway's jar, that every top-level class is marked. */
  static final String REQUIRE_EXPLICIT_NULL_MARKING = "RequireExplicitNullMarking";

  private NullAway() {}

  /**
   * Whether NullAway runs: it needs Error Prone.
   *
   * @param sterling the project's {@code sterling} extension
   * @return true while both Error Prone and NullAway are on
   */
  static Provider<Boolean> active(SterlingExtension sterling) {
    return sterling
        .getErrorProne()
        .getEnabled()
        .zip(sterling.getNullAway().getEnabled(), (errorProne, nullAway) -> errorProne && nullAway);
  }

  /**
   * Adds NullAway to the {@code errorprone} configuration, and JSpecify to every source set's
   * compile-only configuration, while NullAway is active.
   *
   * <p>NullAway runs on every {@code JavaCompile}, so a {@code @NullMarked} package in any source
   * set, such as an {@code integrationTest} suite or test fixtures, needs the annotations. Source
   * sets are taken as they appear, so ones added after Sterling is applied are covered.
   *
   * <p>JSpecify is compile-only: annotations aren't needed at runtime, and Spring Boot apps already
   * get it through {@code spring-core}.
   *
   * @param project a project with the {@code java} and {@code net.ltgt.errorprone} plugins applied
   * @param active whether NullAway runs
   */
  static void addDependencies(Project project, Provider<Boolean> active) {
    ToolDependencies.addWhenOn(
        project,
        "errorprone",
        "com.uber.nullaway",
        "nullaway",
        ToolVersions.get("nullaway"),
        active);
    project
        .getExtensions()
        .getByType(SourceSetContainer.class)
        .configureEach(sourceSet ->
            ToolDependencies.addWhenOn(
                project,
                sourceSet.getCompileOnlyConfigurationName(),
                "org.jspecify",
                "jspecify",
                ToolVersions.get("jspecify"),
                active));
  }

  /**
   * NullAway's check severity: error while active, nothing while not, since naming the check
   * without its jar would fail Error Prone.
   *
   * <p>With {@code errorsAsWarnings} it's a warning: an explicit severity is applied after Error
   * Prone's blanket demotion and would otherwise override it.
   *
   * @param active whether NullAway runs
   * @param errorsAsWarnings whether Error Prone's errors are reported as warnings
   * @return the check entries to add to Error Prone's options
   */
  static Provider<Map<String, CheckSeverity>> checks(
      Provider<Boolean> active, Provider<Boolean> errorsAsWarnings) {
    return active.zip(
        errorsAsWarnings,
        (on, demoted) ->
            on
                ? Map.of(CHECK, demoted ? CheckSeverity.WARN : CheckSeverity.ERROR)
                : Map.<String, CheckSeverity>of());
  }

  /**
   * The {@code RequireExplicitNullMarking} severity: error while NullAway is active and {@code
   * nullAway.requireExplicitNullMarking} is on, nothing otherwise.
   *
   * <p>The check lives in NullAway's jar, so naming it while NullAway is off would fail Error Prone
   * with an unknown check. Like {@link #checks}, it's a warning with {@code errorsAsWarnings}, and
   * it's applied before {@code errorProne.disable(...)}, so that can still turn it off.
   *
   * @param active whether NullAway runs
   * @param required the {@code requireExplicitNullMarking} setting
   * @param errorsAsWarnings whether Error Prone's errors are reported as warnings
   * @return the check entries to add to Error Prone's options on {@code main}'s compilation
   */
  static Provider<Map<String, CheckSeverity>> requireExplicitNullMarking(
      Provider<Boolean> active, Provider<Boolean> required, Provider<Boolean> errorsAsWarnings) {
    return active
        .zip(required, (on, requested) -> on && requested)
        .zip(
            errorsAsWarnings,
            (on, demoted) ->
                on
                    ? Map.of(
                        REQUIRE_EXPLICIT_NULL_MARKING,
                        demoted ? CheckSeverity.WARN : CheckSeverity.ERROR)
                    : Map.<String, CheckSeverity>of());
  }

  /**
   * NullAway's options while active: check only {@code @NullMarked} code, check each method's body
   * against its {@code @Contract}, treat test assertion libraries' assertions as null checks,
   * respect explicit {@code @Nullable} and {@code @NonNull} annotations on unmarked code, and use
   * JSpecify mode when {@code jspecifyMode} is on.
   *
   * <p>A project's own {@code options.errorprone.option(...)} for any of these wins, since it's
   * added to the same map after Sterling's entries. The exception is {@code
   * AcknowledgeRestrictiveAnnotations} under {@code jspecifyMode}: NullAway turns it on whenever
   * JSpecify mode is on, whatever the option says.
   *
   * @param active whether NullAway runs
   * @param jspecifyMode whether NullAway runs in JSpecify mode
   * @return the check options to add to Error Prone's options
   */
  static Provider<Map<String, String>> checkOptions(
      Provider<Boolean> active, Provider<Boolean> jspecifyMode) {
    return active.zip(jspecifyMode, NullAway::options);
  }

  /**
   * The option entries {@link #checkOptions} provides.
   *
   * <p>{@code AcknowledgeRestrictiveAnnotations} makes {@code @NullMarked} code respect an explicit
   * {@code @Nullable} or {@code @NonNull} on unmarked code, such as a sibling package that isn't
   * {@code @NullMarked} yet or a third-party jar, which NullAway otherwise treats as unannotated.
   *
   * <p>No {@code CustomContractAnnotations}: NullAway honours any annotation named {@code
   * Contract}, such as Spring's and AssertJ's, without it.
   *
   * @param active whether NullAway runs
   * @param jspecifyMode whether NullAway runs in JSpecify mode
   * @return no options while NullAway is off; otherwise {@code OnlyNullMarked}, {@code
   *     CheckContracts}, {@code HandleTestAssertionLibraries} and {@code
   *     AcknowledgeRestrictiveAnnotations}, plus {@code JSpecifyMode} when it's on
   */
  static Map<String, String> options(boolean active, boolean jspecifyMode) {
    if (!active) {
      return Map.of();
    }
    // Ordered: Error Prone's options are a task input, and Map.copyOf's order differs per JVM.
    Map<String, String> options = new LinkedHashMap<>();
    options.put(CHECK + ":OnlyNullMarked", "true");
    options.put(CHECK + ":CheckContracts", "true");
    options.put(CHECK + ":HandleTestAssertionLibraries", "true");
    options.put(CHECK + ":AcknowledgeRestrictiveAnnotations", "true");
    if (jspecifyMode) {
      options.put(CHECK + ":JSpecifyMode", "true");
    }
    return Collections.unmodifiableMap(options);
  }
}
