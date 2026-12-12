package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.gradle.api.Action;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFile;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * The {@code stlBugsBaseline} task: writes every SpotBugs finding in main's classes to the baseline
 * {@code spotbugsMain} reads, so only findings added later fail {@code stlBugs}.
 *
 * <p>Its own SpotBugs task analyses the classes with the project's settings but no baseline, and
 * writes a report to {@code build/sterling/spotbugs-baseline.xml}. This task keeps that report's
 * {@code <BugInstance>} elements, which SpotBugs matches by their {@code instanceHash}, and drops
 * the rest: timestamps, the analysed jars' absolute paths, the summary and the pattern
 * descriptions. The findings are sorted by pattern, class and content, with attributes sorted by
 * name, one element per line and {@code \n} line endings, so a refresh changes the file only where
 * a finding changed or moved.
 *
 * <p>It changes a file in the project, so it never counts as up to date and {@code stlCheck} never
 * runs it.
 */
@UntrackedTask(because = "It writes a file in the project, like stlFmt.")
public abstract class SpotbugsBaselineTask extends DefaultTask {
  /** The suggested baseline, relative to the module. */
  public static final String SUGGESTED = "config/spotbugs/baseline.xml";

  /** Why the task fails without a baseline, and what to set. */
  public static final String NO_BASELINE =
      Troubleshooting.NO_BASELINE.after(
          "stlBugsBaseline writes the baseline spotbugsMain reads, and none is set. Set"
              + " sterling { spotbugs { baselineFile = file(\""
              + SUGGESTED
              + "\") } }, then run it again.");

  /** Creates the task. Sterling registers it as {@code stlBugsBaseline}; Gradle instantiates it. */
  public SpotbugsBaselineTask() {}

  /**
   * The report of the SpotBugs task that ran without a baseline.
   *
   * @return the report, which is missing when main has no classes
   */
  @Internal
  public abstract RegularFileProperty getRawReport();

  /**
   * Main's class directories: with no class in them, SpotBugs didn't run and the baseline is empty.
   *
   * @return the class directories
   */
  @Internal
  public abstract ConfigurableFileCollection getClassDirectories();

  /**
   * The baseline to write, from the SpotBugs extension's {@code baselineFile}.
   *
   * @return the baseline file
   */
  @Internal
  public abstract RegularFileProperty getBaselineFile();

  /**
   * Whether the project applies {@code java}: without it there are no classes to analyse.
   *
   * @return true once the {@code java} plugin is applied
   */
  @Internal
  public abstract Property<Boolean> getJavaApplied();

  /**
   * The root project's directory, which the logged path is relative to.
   *
   * @return the root project directory
   */
  @Internal
  public abstract DirectoryProperty getRootDirectory();

  /** Writes the baseline. */
  @TaskAction
  public void write() {
    File baseline = requireBaseline(getBaselineFile());
    String shown = SourcePaths.relative(getRootDirectory().get().getAsFile().toPath(), baseline);
    // spotbugsMain is NO-SOURCE without classes and never reads the file, so none is needed.
    if (getClassDirectories().getAsFileTree().isEmpty()) {
      getLogger()
          .lifecycle(
              "No classes for SpotBugs to analyse: "
                  + shown
                  + (baseline.isFile()
                      ? " was left as it is."
                      : " wasn't written. Run "
                          + getPath()
                          + " again once the project has classes."));
      return;
    }
    File raw = getRawReport().get().getAsFile();
    List<Element> bugs =
        raw.isFile()
            ? Xml.children(Xml.parseReport(raw, "SpotBugs").getDocumentElement(), "BugInstance")
            : List.of();
    write(baseline.toPath(), render(bugs));
    if (bugs.isEmpty()) {
      // The file stays: spotbugsMain fails on a baselineFile that doesn't exist.
      getLogger()
          .lifecycle(
              "SpotBugs found nothing: wrote an empty baseline to "
                  + shown
                  + ", which spotbugsMain needs while spotbugs.baselineFile names it.");
    } else {
      getLogger()
          .lifecycle(
              "Wrote "
                  + bugs.size()
                  + (bugs.size() == 1 ? " SpotBugs finding" : " SpotBugs findings")
                  + " to "
                  + shown
                  + ".");
    }
  }

  /**
   * The baseline file, or a failure saying how to set one.
   *
   * @param baseline the SpotBugs extension's {@code baselineFile}
   * @return the file
   * @throws GradleException when no baseline is set
   */
  static File requireBaseline(Provider<RegularFile> baseline) {
    if (!baseline.isPresent()) {
      throw new GradleException(NO_BASELINE);
    }
    return baseline.get().getAsFile();
  }

  /**
   * An action that fails the task it runs in when no baseline is set, so SpotBugs never runs for
   * nothing.
   *
   * @param baseline the SpotBugs extension's {@code baselineFile}
   * @return the action
   */
  public static Action<Task> requiresBaseline(Provider<RegularFile> baseline) {
    return new RequireBaseline(baseline);
  }

  // A class rather than a lambda, so the configuration cache can store it.
  private static final class RequireBaseline implements Action<Task> {
    private final Provider<RegularFile> baseline;

    RequireBaseline(Provider<RegularFile> baseline) {
      this.baseline = baseline;
    }

    @Override
    public void execute(Task task) {
      requireBaseline(baseline);
    }
  }

  /**
   * The baseline's text for a report's findings.
   *
   * @param bugs the report's {@code <BugInstance>} elements
   * @return the file's text, sorted, with {@code \n} line endings
   */
  static String render(List<Element> bugs) {
    List<Rendered> rendered = new ArrayList<>();
    for (Element bug : bugs) {
      StringBuilder text = new StringBuilder();
      element(bug, 1, text);
      rendered.add(new Rendered(bug.getAttribute("type"), primaryClass(bug), text.toString()));
    }
    rendered.sort(
        Comparator.comparing(Rendered::type)
            .thenComparing(Rendered::className)
            .thenComparing(Rendered::text));
    StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    if (rendered.isEmpty()) {
      return out.append("<BugCollection/>\n").toString();
    }
    out.append("<BugCollection>\n");
    rendered.forEach(bug -> out.append(bug.text()));
    return out.append("</BugCollection>\n").toString();
  }

  private record Rendered(String type, String className, String text) {}

  private static String primaryClass(Element bug) {
    for (Element child : Xml.children(bug, "Class")) {
      if (child.getAttribute("primary").equals("true")) {
        return child.getAttribute("classname");
      }
    }
    return "";
  }

  // One element per line; an element with only text keeps it on its line.
  private static void element(Element element, int depth, StringBuilder out) {
    out.append("  ".repeat(depth)).append('<').append(element.getTagName());
    Map<String, String> attributes = new TreeMap<>();
    NamedNodeMap map = element.getAttributes();
    for (int i = 0; i < map.getLength(); i++) {
      Node attribute = map.item(i);
      attributes.put(attribute.getNodeName(), attribute.getNodeValue());
    }
    attributes.forEach((name, value) ->
        out.append(' ').append(name).append("=\"").append(escape(value, true)).append('"'));
    List<Element> children = new ArrayList<>();
    for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child instanceof Element childElement) {
        children.add(childElement);
      }
    }
    String text = children.isEmpty() ? element.getTextContent().strip() : "";
    if (children.isEmpty() && text.isEmpty()) {
      out.append("/>\n");
    } else if (children.isEmpty()) {
      out.append('>').append(escape(text, false)).append("</").append(element.getTagName());
      out.append(">\n");
    } else {
      out.append(">\n");
      children.forEach(child -> element(child, depth + 1, out));
      out.append("  ".repeat(depth)).append("</").append(element.getTagName()).append(">\n");
    }
  }

  private static String escape(String value, boolean attribute) {
    StringBuilder out = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '&' -> out.append("&amp;");
        case '<' -> out.append("&lt;");
        case '>' -> out.append("&gt;");
        case '"' -> out.append(attribute ? "&quot;" : "\"");
        case '\n' -> out.append(attribute ? "&#10;" : "\n");
        // Text keeps \n alone, so the file's line endings stay \n on every platform.
        case '\r' -> out.append(attribute ? "&#13;" : "");
        default -> out.append(c);
      }
    }
    return out.toString();
  }

  private static void write(Path file, String text) {
    try {
      Path parent = file.toAbsolutePath().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(file, text, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
