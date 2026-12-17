package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.Meta;

/** Tells which fixture a run used, given as a name under {@code fixtures/} or as a path. */
final class FixtureNames {
  private FixtureNames() {}

  /** Whether the run's fixture is the one named, such as {@code greenfield}. */
  static boolean is(Meta meta, String name) {
    String fixture = normalized(meta);
    return fixture.equals(name) || fixture.endsWith("/" + name);
  }

  /** Whether it is one of {@code unsupported/*}, which a skill must leave unchanged. */
  static boolean isUnsupported(Meta meta) {
    String fixture = normalized(meta);
    return fixture.startsWith("unsupported/") || fixture.contains("/unsupported/");
  }

  private static String normalized(Meta meta) {
    String fixture = meta.fixture().replace('\\', '/');
    return fixture.endsWith("/") ? fixture.substring(0, fixture.length() - 1) : fixture;
  }
}
