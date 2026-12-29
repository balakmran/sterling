package dev.balakmran.sterling.tables;

import com.google.errorprone.BugCheckerInfo;
import com.google.errorprone.BugPattern.SeverityLevel;
import com.google.errorprone.scanner.BuiltInCheckerSuppliers;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/**
 * Lists the checks of the Error Prone and the patterns of the SpotBugs on the class path.
 *
 * <p>A demoted Error Prone error prints as a warning, so telling the two apart takes each check's
 * own severity.
 */
public final class RuleTables {
  /** The patterns SpotBugs' manual has no anchor for. */
  private static final Set<String> UNDOCUMENTED =
      Set.of(
          "BC_IMPOSSIBLE_CAST_PRIMITIVE_ARRAY",
          "IS_INCONSISTENT_SYNC",
          "NP_METHOD_PARAMETER_RELAXING_ANNOTATION");

  private RuleTables() {}

  /**
   * Writes the tables.
   *
   * @param args the directory to write {@code error-prone-checks.tsv} and {@code
   *     spotbugs-patterns.txt} to
   * @throws Exception if a tool's list can't be read or a file can't be written
   */
  public static void main(String[] args) throws Exception {
    Path directory = Files.createDirectories(Path.of(args[0]));
    write(directory.resolve("error-prone-checks.tsv"), errorProneChecks());
    write(directory.resolve("spotbugs-patterns.txt"), spotbugsPatterns());
  }

  // Always \n, so the jar is the same whichever system builds it.
  private static void write(Path file, Set<String> lines) throws IOException {
    Files.writeString(file, String.join("\n", lines) + "\n");
  }

  // One line per check: name, ERROR or WARNING, ON or OFF, and its page, which may be empty.
  private static Set<String> errorProneChecks() {
    Set<String> lines = new TreeSet<>();
    Stream.of(
            BuiltInCheckerSuppliers.ENABLED_ERRORS,
            BuiltInCheckerSuppliers.ENABLED_WARNINGS,
            BuiltInCheckerSuppliers.DISABLED_CHECKS)
        .flatMap(Set::stream)
        .forEach(check -> lines.add(line(check)));
    return lines;
  }

  private static String line(BugCheckerInfo check) {
    // A suggestion fails nothing either.
    String severity = check.defaultSeverity() == SeverityLevel.ERROR ? "ERROR" : "WARNING";
    String link = check.linkUrl();
    String on = BuiltInCheckerSuppliers.DISABLED_CHECKS.contains(check) ? "OFF" : "ON";
    return String.join(
        "\t", List.of(check.canonicalName(), severity, on, link == null ? "" : link));
  }

  private static Set<String> spotbugsPatterns() throws Exception {
    try (InputStream in = RuleTables.class.getResourceAsStream("/findbugs.xml")) {
      if (in == null) {
        throw new IllegalStateException("SpotBugs' findbugs.xml isn't on the class path.");
      }
      var patterns =
          DocumentBuilderFactory.newInstance()
              .newDocumentBuilder()
              .parse(in)
              .getElementsByTagName("BugPattern");
      Set<String> names = new TreeSet<>();
      for (int i = 0; i < patterns.getLength(); i++) {
        names.add(((Element) patterns.item(i)).getAttribute("type"));
      }
      names.removeAll(UNDOCUMENTED);
      return names;
    }
  }
}
