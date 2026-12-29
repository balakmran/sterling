package dev.balakmran.sterling.internal;

import java.io.File;
import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

/**
 * Tells which SpotBugs findings are on code that changed since a git reference.
 *
 * <p>SpotBugs locates a finding in up to three ways, and the most precise one decides: the lines it
 * gives the finding itself, all of them and not only the one printed; else the finding's method;
 * else its class. A finding on a field ends up at its class, since class files hold no lines for
 * fields. With no lines at all, it's new when its file changed.
 */
final class SpotbugsNewCode {
  private final ChangedLines.Result changed;
  private final Function<String, @Nullable String> repositoryPath;

  /**
   * Creates the test for one module.
   *
   * @param changed the lines changed since the reference
   * @param sourceDirectories main's source directories, which the report's paths are relative to
   */
  SpotbugsNewCode(ChangedLines.Result changed, List<File> sourceDirectories) {
    this.changed = changed;
    this.repositoryPath = RepositoryPaths.ofSources(changed.workTree(), sourceDirectories);
  }

  /**
   * Whether a finding is on new code.
   *
   * @param bug the report's {@code <BugInstance>}
   * @return true when it is, or when its source isn't in the work tree, where nothing shows its age
   */
  boolean isNew(Element bug) {
    Element type = primary(Xml.children(bug, "Class"));
    Element whole = type == null ? null : sourceLine(type);
    // Some detectors give the class's own range as the finding's line: no more precise than it.
    List<Element> own =
        Xml.children(bug, "SourceLine").stream()
            .filter(line -> start(line) > 0 && !sameRange(line, whole))
            .toList();
    if (!own.isEmpty()) {
      return anyTouched(own);
    }
    Element method =
        Xml.children(bug, "Method").stream()
            // With none of its own, SpotBugs marks one it only mentions, which has a role.
            .filter(each -> isPrimary(each) && !each.hasAttribute("role"))
            .findFirst()
            .map(SpotbugsNewCode::sourceLine)
            .orElse(null);
    if (method != null && start(method) > 0) {
      return anyTouched(List.of(method));
    }
    if (whole != null && start(whole) > 0) {
      return anyTouched(List.of(whole));
    }
    Element line = SpotbugsSummaryTask.sourceLine(bug);
    String path = line == null ? null : path(line);
    return path == null || changed.touches(path);
  }

  // Lines in a source that isn't in the work tree say nothing, unless there are no others.
  private boolean anyTouched(List<Element> lines) {
    boolean known = false;
    for (Element line : lines) {
      String path = path(line);
      if (path != null) {
        known = true;
        int start = start(line);
        int end = SpotbugsSummaryTask.parseLine(line.getAttribute("end"));
        if (changed.touches(path, start, Math.max(start, end))) {
          return true;
        }
      }
    }
    return !known;
  }

  private @Nullable String path(Element line) {
    return line.hasAttribute("sourcepath")
        ? repositoryPath.apply(line.getAttribute("sourcepath"))
        : null;
  }

  private static int start(Element line) {
    return SpotbugsSummaryTask.parseLine(line.getAttribute("start"));
  }

  private static boolean sameRange(Element line, @Nullable Element whole) {
    return whole != null
        && line.getAttribute("sourcepath").equals(whole.getAttribute("sourcepath"))
        && line.getAttribute("start").equals(whole.getAttribute("start"))
        && line.getAttribute("end").equals(whole.getAttribute("end"));
  }

  private static @Nullable Element sourceLine(Element element) {
    List<Element> lines = Xml.children(element, "SourceLine");
    return lines.isEmpty() ? null : lines.get(0);
  }

  private static @Nullable Element primary(List<Element> elements) {
    return elements.stream()
        .filter(SpotbugsNewCode::isPrimary)
        .findFirst()
        .orElse(elements.isEmpty() ? null : elements.get(0));
  }

  private static boolean isPrimary(Element element) {
    return "true".equals(element.getAttribute("primary"));
  }
}
