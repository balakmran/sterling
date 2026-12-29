package dev.balakmran.sterling.internal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * What Sterling knows about the pinned tools' own rules: Error Prone's severity for each check, and
 * where a rule is documented.
 *
 * <p>Sterling's build lists them from the pinned Error Prone and SpotBugs. A project that overrides
 * a tool's version, or adds checks of its own, can have rules that aren't listed.
 */
final class Rules {
  private static final String DIRECTORY = "/dev/balakmran/sterling/";
  private static final String NULL_AWAY = "https://github.com/apache/nullaway/wiki/Error-Messages";
  private static final String SPOTBUGS =
      "https://spotbugs.readthedocs.io/en/latest/bugDescriptions.html#";

  private Rules() {}

  /**
   * One Error Prone check.
   *
   * @param error whether its own severity is an error
   * @param off whether Error Prone leaves it off by default
   * @param link its page, or null when it has none
   */
  private record Check(boolean error, boolean off, @Nullable String link) {}

  /**
   * Whether an Error Prone check is an error unless the project says otherwise.
   *
   * <p>A check that isn't listed counts as one: a gate shouldn't let it pass silently.
   *
   * @param check the check's name
   * @return false only for a check that's known to be a warning
   */
  static boolean errorByDefault(String check) {
    Check known = Holder.CHECKS.get(check);
    return known == null || known.error();
  }

  /**
   * Whether Error Prone leaves a check off by default.
   *
   * @param check the check's name
   * @return true only for a check that's known to be off
   */
  static boolean offByDefault(String check) {
    Check known = Holder.CHECKS.get(check);
    return known != null && known.off();
  }

  /**
   * The page that explains a rule.
   *
   * @param tool the finding's tool, such as {@code ErrorProne}
   * @param rule its rule, or null when it has none
   * @return the page's address, or null when there is none or the rule isn't known
   */
  static @Nullable String helpUri(String tool, @Nullable String rule) {
    if (rule == null) {
      return null;
    }
    return switch (tool) {
      case "ErrorProne" -> {
        Check check = Holder.CHECKS.get(rule);
        yield check == null ? null : check.link();
      }
      // The page lists NullAway's messages, none of which is RequireExplicitNullMarking's.
      case "NullAway" -> rule.equals("NullAway") ? NULL_AWAY : null;
      case "SpotBugs" ->
          Holder.PATTERNS.contains(rule)
              ? SPOTBUGS + rule.toLowerCase(Locale.ROOT).replace('_', '-')
              : null;
      default -> null;
    };
  }

  // Loaded once, on first use.
  private static final class Holder {
    static final Map<String, Check> CHECKS = checks();
    static final Set<String> PATTERNS = Set.copyOf(lines("spotbugs-patterns.txt"));

    private static Map<String, Check> checks() {
      Map<String, Check> checks = new HashMap<>();
      for (String line : lines("error-prone-checks.tsv")) {
        String[] fields = line.split("\t", -1);
        checks.put(
            fields[0],
            new Check(
                fields[1].equals("ERROR"),
                fields[2].equals("OFF"),
                fields[3].isEmpty() ? null : fields[3]));
      }
      return Map.copyOf(checks);
    }
  }

  private static List<String> lines(String name) {
    try (InputStream in = Rules.class.getResourceAsStream(DIRECTORY + name)) {
      if (in == null) {
        throw new IllegalStateException("Sterling's " + name + " is missing from the jar.");
      }
      return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList();
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read Sterling's " + name + " from the jar", e);
    }
  }
}
