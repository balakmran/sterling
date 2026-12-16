package dev.balakmran.sterling;

import java.lang.reflect.InvocationTargetException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/** fix-cves' matching, in its Scan.java: the version order, OSV's advisories and the choice. */
final class CveMatching {
  private static final Class<?> SCAN = Scripts.load("fix-cves", "Scan.java", "Scan");
  private static final Class<?> VERSIONS = Scripts.load("fix-cves", "Scan.java", "Scan$Versions");
  private static final Class<?> DATABASE = Scripts.load("fix-cves", "Scan.java", "Scan$Database");

  /** How many releases one suggestion tries at most. */
  static final int TRIES = (Integer) field(SCAN, "TRIES");

  /** Maven's version order. */
  @SuppressWarnings("unchecked")
  static final Comparator<String> ORDER = (Comparator<String>) field(VERSIONS, "ORDER");

  private CveMatching() {}

  private static Object field(Class<?> type, String name) {
    try {
      return type.getField(name).get(null);
    } catch (ReflectiveOperationException e) {
      throw new LinkageError(e.getMessage(), e);
    }
  }

  static boolean isEarly(String version) {
    return (Boolean) Scripts.call(VERSIONS, "isEarly", null, version);
  }

  static boolean suits(String from, String to) {
    return (Boolean) Scripts.call(VERSIONS, "suits", null, from, to);
  }

  static boolean same(String a, String b, int count) {
    return (Boolean) Scripts.call(VERSIONS, "same", null, a, b, count);
  }

  static String jump(String from, String to) {
    return (String) Scripts.call(VERSIONS, "jump", null, from, to);
  }

  /**
   * Reads advisories, as OSV's JSON parsed to maps and lists.
   *
   * @param records the advisories
   * @return the database, which needs no smallest number of them
   */
  static Database database(List<Map<String, Object>> records) {
    try {
      return new Database(
          DATABASE.getConstructor(Iterable.class, int.class).newInstance(records, 0));
    } catch (InvocationTargetException e) {
      throw new AssertionError(e.getCause());
    } catch (ReflectiveOperationException e) {
      throw new LinkageError(e.getMessage(), e);
    }
  }

  /**
   * Scan.choose's suggestion for a vulnerable module.
   *
   * @return lowestClean, newestCleanPatch and leastVulnerable, each null when there is none
   */
  @SuppressWarnings("unchecked")
  static Map<String, @Nullable Object> choose(
      Database db, String name, String version, List<String> releases, Predicate<String> served) {
    return (Map<String, @Nullable Object>)
        Scripts.call(SCAN, "choose", null, db.java(), name, version, releases, served);
  }

  /** Scan.Database, for the calls a test makes. */
  record Database(Object java) {
    @SuppressWarnings("unchecked")
    Set<String> ids(String name, String version) {
      return (Set<String>) Scripts.call(DATABASE, "ids", java, name, version);
    }

    @SuppressWarnings("unchecked")
    Set<String> suspected(String name, String version) {
      return (Set<String>) Scripts.call(DATABASE, "suspected", java, name, version);
    }

    boolean isClean(String name, String version) {
      return (Boolean) Scripts.call(DATABASE, "isClean", java, name, version);
    }
  }
}
