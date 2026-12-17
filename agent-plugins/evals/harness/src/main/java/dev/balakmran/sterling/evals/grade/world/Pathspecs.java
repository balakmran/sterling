package dev.balakmran.sterling.evals.grade.world;

/**
 * The few pathspecs the verify scripts gave git: a directory, which matches everything below it, a
 * file, and {@code *.ext}, which matches a file name ending so at any depth.
 */
final class Pathspecs {
  private Pathspecs() {}

  /**
   * Whether a path matches any of the pathspecs.
   *
   * @param path a path with {@code /} separators
   * @param specs the pathspecs; none matches every path
   * @return true if it matches
   */
  static boolean matches(String path, String... specs) {
    if (specs.length == 0) {
      return true;
    }
    for (String spec : specs) {
      if (spec.startsWith("*") ? path.endsWith(spec.substring(1)) : isUnder(path, spec)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isUnder(String path, String spec) {
    return path.equals(spec) || path.startsWith(spec.endsWith("/") ? spec : spec + "/");
  }
}
