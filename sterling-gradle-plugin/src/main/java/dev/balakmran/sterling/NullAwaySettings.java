package dev.balakmran.sterling;

import org.gradle.api.provider.Property;

/**
 * Settings for NullAway, which reports possible {@code NullPointerException}s at compile time.
 *
 * <p>NullAway only checks code annotated {@code @NullMarked}, so a project adopts it one package at
 * a time by annotating that package's {@code package-info.java}. It reads JSpecify's annotations;
 * Sterling adds {@code org.jspecify:jspecify} to every source set's compile-only configuration
 * while NullAway is on.
 *
 * <p>In every profile, {@code @NullMarked} code also respects an explicit {@code @Nullable} or
 * {@code @NonNull} on unmarked code, such as a sibling package that isn't marked yet or a
 * third-party jar ({@code NullAway:AcknowledgeRestrictiveAnnotations}). That can add findings; a
 * project turns it off with {@code options.errorprone.option(...)}, unless {@link
 * #getJspecifyMode()} is on, which turns it on regardless.
 */
public abstract class NullAwaySettings {
  /** Creates the settings. Gradle instantiates this class for the {@code sterling} extension. */
  public NullAwaySettings() {}

  /**
   * Whether NullAway checks {@code @NullMarked} code.
   *
   * <p>Defaults to true in every profile, because it does nothing until a package opts in. It needs
   * Error Prone, so it's also off whenever {@link ErrorProneSettings#getEnabled()} is false.
   *
   * @return the enabled property
   */
  public abstract Property<Boolean> getEnabled();

  /**
   * Whether NullAway runs in JSpecify mode, which also checks nullness in generic type arguments,
   * arrays and varargs.
   *
   * <p>Defaults to true only in {@code STRICT}. Spring describes the mode as still under
   * development and recommends turning it on as a second step, once a codebase is clean without it;
   * most false positives on generic and lambda-heavy code come from it.
   *
   * @return the JSpecify mode property
   */
  public abstract Property<Boolean> getJspecifyMode();
}
