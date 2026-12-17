package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

/** Parsing the XML of a tool's report, which never fetches anything the report names. */
class XmlTest {
  @TempDir Path dir;

  @Test
  void aReportWithADocumentTypeIsParsedWithoutLoadingItsDtd() throws IOException {
    // As JaCoCo's reports: a public identifier, and a system one that isn't there to load.
    Path report =
        Files.writeString(
            dir.resolve("report.xml"),
            """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
            <report name="app"><package name="p"/></report>
            """);

    Element root = Xml.parseReport(report.toFile(), "JaCoCo").getDocumentElement();

    assertThat(root.getAttribute("name")).isEqualTo("app");
    assertThat(Xml.children(root, "package")).hasSize(1);
  }

  @Test
  void aReportThatIsNotXmlIsNamedWithItsTool() throws IOException {
    Path report = Files.writeString(dir.resolve("report.xml"), "<report>");

    assertThatThrownBy(() -> Xml.parseReport(report.toFile(), "SpotBugs"))
        .isInstanceOf(GradleException.class)
        .hasMessageStartingWith("Couldn't read SpotBugs's report " + report + ": ");
  }

  @Test
  void aFileAUserWritesIsRejectedForAnyDocumentTypeDeclaration() throws Exception {
    var strict = Xml.strictBuilder();

    assertThatThrownBy(
            () -> strict.parse(new InputSource(new StringReader("<!DOCTYPE filter><filter/>"))))
        .isInstanceOf(SAXParseException.class);
    assertThat(
            Xml.strictBuilder()
                .parse(new InputSource(new StringReader("<filter/>")))
                .getDocumentElement()
                .getNodeName())
        .isEqualTo("filter");
  }

  @Test
  void anEntityReferenceIsLeftAsOneAndNotExpanded() throws IOException {
    Path report =
        Files.writeString(
            dir.resolve("report.xml"),
            """
            <?xml version="1.0"?>
            <!DOCTYPE report [<!ENTITY name "app">]>
            <report>&name;</report>
            """);

    Document document = Xml.parseReport(report.toFile(), "JaCoCo");

    assertThat(document.getDocumentElement().getFirstChild().getNodeType())
        .isEqualTo(Node.ENTITY_REFERENCE_NODE);
  }

  @Test
  void nothingTheReportNamesIsFetched() throws Exception {
    AtomicInteger connections = new AtomicInteger();
    ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
    server.setSoTimeout(100);
    Thread listener =
        new Thread(() -> {
          while (!server.isClosed()) {
            try {
              server.accept().close();
              connections.incrementAndGet();
            } catch (SocketTimeoutException e) {
              // Looks again until the test closes the server.
            } catch (IOException e) {
              return;
            }
          }
        });
    listener.start();
    try {
      String url = "http://127.0.0.1:" + server.getLocalPort();
      Path report =
          Files.writeString(
              dir.resolve("report.xml"),
              """
              <?xml version="1.0"?>
              <!DOCTYPE report SYSTEM "%1$s/report.dtd" [
                <!ENTITY general SYSTEM "%1$s/general">
                <!ENTITY %% parameter SYSTEM "%1$s/parameter">
                %%parameter;
              ]>
              <report xmlns:xi="http://www.w3.org/2001/XInclude">&general;<xi:include href="%1$s/included"/></report>
              """
                  .formatted(url));

      try {
        Xml.parseReport(report.toFile(), "JaCoCo");
      } catch (GradleException e) {
        // Whether it parses is no matter: it mustn't have fetched what it named.
      }
      Thread.sleep(300);
    } finally {
      server.close();
      listener.join();
    }

    assertThat(connections).hasValue(0);
  }
}
