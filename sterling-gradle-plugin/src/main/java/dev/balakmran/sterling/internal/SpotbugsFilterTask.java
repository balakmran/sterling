package dev.balakmran.sterling.internal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * The {@code stlSpotbugsFilter} task: writes the exclude filter {@code spotbugsMain} uses.
 *
 * <p>The filter holds the {@code <Match>} elements of Sterling's default filter, then those of the
 * project's {@code sterling.spotbugs.excludeFilter} if set, then one for each class compiled from
 * generated sources. A project's filter therefore adds exclusions; it can't remove Sterling's.
 *
 * <p>Class files don't record which directory their source came from, so a filter can't match
 * {@code build/generate*} by path. The generated classes come from the list {@code
 * stlGeneratedClasses} writes; each one's {@code <Match>} covers its nested classes too.
 */
@CacheableTask
public abstract class SpotbugsFilterTask extends DefaultTask {
  private static final String ROOT = "FindBugsFilter";
  private static final String MATCH = "Match";

  /**
   * Creates the task. Sterling registers it as {@code stlSpotbugsFilter}; Gradle instantiates it.
   */
  public SpotbugsFilterTask() {}

  /**
   * The text of Sterling's default filter, read from the plugin jar when the task is configured.
   *
   * @return the default filter's XML
   */
  @Input
  public abstract Property<String> getSterlingFilter();

  /**
   * The project's own exclude filter, if it set one.
   *
   * @return the project's filter file
   */
  @InputFile
  @Optional
  @PathSensitive(PathSensitivity.NONE)
  public abstract RegularFileProperty getConsumerFilter();

  /**
   * The classes compiled from generated sources, which SpotBugs skips: the list {@code
   * stlGeneratedClasses} writes, one class name per line.
   *
   * @return the generated-class list
   */
  @InputFile
  @PathSensitive(PathSensitivity.NONE)
  public abstract RegularFileProperty getGeneratedClasses();

  /**
   * Where the merged filter is written.
   *
   * @return the merged filter file
   */
  @OutputFile
  public abstract RegularFileProperty getMergedFilter();

  /**
   * Writes the merged filter.
   *
   * @throws GradleException if either filter isn't a valid SpotBugs filter
   */
  @TaskAction
  public void write() {
    Path consumer =
        getConsumerFilter().isPresent() ? getConsumerFilter().get().getAsFile().toPath() : null;
    List<String> generated = GeneratedClassesTask.read(getGeneratedClasses().get().getAsFile());
    Path merged = getMergedFilter().get().getAsFile().toPath();
    try {
      Files.writeString(
          merged, merge(getSterlingFilter().get(), consumer, generated), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't write " + merged, e);
    }
  }

  /**
   * Merges two SpotBugs exclude filters into one, and excludes the given generated classes.
   *
   * <p>Only the {@code <Match>} children of each {@code <FindBugsFilter>} root are kept, Sterling's
   * first. Either filter may declare SpotBugs's XML namespace; the result doesn't. Document type
   * declarations are rejected, so a filter can't pull in external entities. Each generated class
   * gets a {@code <Match>} on its name that also covers its nested classes.
   *
   * <p>The project's filter is parsed from its bytes, so it may be in any encoding its XML
   * declaration names, such as ISO-8859-1. The merged filter is written as UTF-8.
   *
   * @param sterlingFilter the XML of Sterling's default filter
   * @param consumerFilter the project's filter file, or null when it has none
   * @param generatedClasses fully qualified names of classes compiled from generated sources
   * @return the merged filter's XML
   * @throws GradleException if either filter can't be parsed or has another root element
   * @throws UncheckedIOException if the project's filter can't be read
   */
  public static String merge(
      String sterlingFilter, @Nullable Path consumerFilter, List<String> generatedClasses) {
    DocumentBuilder builder = Xml.strictBuilder();
    Document merged = builder.newDocument();
    Element root = merged.createElement(ROOT);
    merged.appendChild(root);
    copyMatches(
        builder,
        new InputSource(new StringReader(sterlingFilter)),
        "Sterling's default SpotBugs filter",
        root);
    if (consumerFilter != null) {
      byte[] bytes;
      try {
        bytes = Files.readAllBytes(consumerFilter);
      } catch (IOException e) {
        throw FileErrors.of("Couldn't read " + consumerFilter, e);
      }
      copyMatches(
          builder,
          new InputSource(new ByteArrayInputStream(bytes)),
          "sterling.spotbugs.excludeFilter (" + consumerFilter + ")",
          root);
    }
    for (String name : generatedClasses) {
      Element match = merged.createElement(MATCH);
      Element type = merged.createElement("Class");
      // A regex: the class itself, or any class nested in it. AutoValue names some $AutoValue_Foo.
      String quoted = name.replace(".", "\\.").replace("$", "\\$");
      type.setAttribute("name", "~" + quoted + "(\\$.*)?");
      match.appendChild(type);
      root.appendChild(match);
    }
    return serialize(merged);
  }

  private static void copyMatches(
      DocumentBuilder builder, InputSource xml, String source, Element target) {
    Element filter;
    try {
      filter = builder.parse(xml).getDocumentElement();
    } catch (SAXException | IOException e) {
      throw new GradleException(source + " isn't valid XML: " + e.getMessage(), e);
    }
    if (!ROOT.equals(filter.getNodeName())) {
      throw new GradleException(
          source + " must have a <" + ROOT + "> root element, not <" + filter.getNodeName() + ">.");
    }
    NodeList children = filter.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child.getNodeType() == Node.ELEMENT_NODE && MATCH.equals(child.getNodeName())) {
        Node copy = target.getOwnerDocument().importNode(child, true);
        dropBlankText(copy);
        target.appendChild(copy);
      }
    }
  }

  // Indentation from the source files would otherwise double up with the output's.
  private static void dropBlankText(Node node) {
    NodeList children = node.getChildNodes();
    for (int i = children.getLength() - 1; i >= 0; i--) {
      Node child = children.item(i);
      if (child.getNodeType() == Node.TEXT_NODE && child.getTextContent().isBlank()) {
        node.removeChild(child);
      } else {
        dropBlankText(child);
      }
    }
  }

  private static String serialize(Document document) {
    try {
      // The JDK's own: newInstance() takes one from the build classpath, and Saxon there rejects
      // these attributes.
      TransformerFactory factory = TransformerFactory.newDefaultInstance();
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
      Transformer transformer = factory.newTransformer();
      transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
      transformer.setOutputProperty(OutputKeys.INDENT, "yes");
      transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
      StringWriter out = new StringWriter();
      transformer.transform(new DOMSource(document), new StreamResult(out));
      return out.toString();
    } catch (TransformerException e) {
      throw new IllegalStateException("Couldn't write the merged SpotBugs filter", e);
    }
  }
}
