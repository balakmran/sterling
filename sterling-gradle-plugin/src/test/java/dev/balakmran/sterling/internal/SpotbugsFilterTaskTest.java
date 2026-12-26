package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpotbugsFilterTaskTest {
  private static final String STERLING =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <!-- a comment outside any Match -->
      <FindBugsFilter>
        <Match>
          <Bug pattern="EI_EXPOSE_REP"/>
        </Match>
      </FindBugsFilter>
      """;

  @TempDir Path dir;

  private Path filter(String xml) throws IOException {
    return Files.writeString(dir.resolve("exclude.xml"), xml);
  }

  @Test
  void anotherXmlLibraryOnTheBuildClasspathIsntUsed() throws IOException {
    // As Saxon on a build's classpath: Gradle runs a task with its plugin's loader as the context
    // one, and JAXP's newInstance() looks for factories there first.
    Path services = Files.createDirectories(dir.resolve("META-INF/services"));
    Files.writeString(services.resolve("javax.xml.transform.TransformerFactory"), "no.Such\n");
    Files.writeString(services.resolve("javax.xml.parsers.DocumentBuilderFactory"), "no.Such\n");
    Thread thread = Thread.currentThread();
    ClassLoader original = thread.getContextClassLoader();
    try (var loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, original)) {
      thread.setContextClassLoader(loader);

      assertThat(SpotbugsFilterTask.merge(STERLING, null, List.of())).contains("EI_EXPOSE_REP");
    } finally {
      thread.setContextClassLoader(original);
    }
  }

  @Test
  void keepsSterlingsMatchesFirstThenTheProjects() throws IOException {
    String consumer =
        """
        <FindBugsFilter xmlns="https://github.com/spotbugs/filter/3.0.0">
          <Match>
            <Class name="app.Bad"/>
          </Match>
        </FindBugsFilter>
        """;

    String merged = SpotbugsFilterTask.merge(STERLING, filter(consumer), List.of());

    assertThat(merged)
        .contains("<FindBugsFilter>")
        .doesNotContain("xmlns")
        .doesNotContain("a comment");
    assertThat(merged.indexOf("EI_EXPOSE_REP")).isLessThan(merged.indexOf("app.Bad"));
  }

  @Test
  void theMergedFilterIsIndentedByTwoWithoutTheSourcesOwnWhitespace() throws IOException {
    String consumer =
        """
        <FindBugsFilter>
          <Match>
            <Or>
              <Class name="app.Bad"/>
              <Method name="old">
                kept text
              </Method>
            </Or>
          </Match>
        </FindBugsFilter>
        """;

    String merged = SpotbugsFilterTask.merge(STERLING, filter(consumer), List.of("gen.Api"));

    assertThat(merged.replace("\r\n", "\n"))
        .isEqualTo(
            """
            <?xml version="1.0" encoding="UTF-8" standalone="no"?>
            <FindBugsFilter>
              <Match>
                <Bug pattern="EI_EXPOSE_REP"/>
              </Match>
              <Match>
                <Or>
                  <Class name="app.Bad"/>
                  <Method name="old">
                    kept text
                  </Method>
                </Or>
              </Match>
              <Match>
                <Class name="~gen\\.Api(\\$.*)?"/>
              </Match>
            </FindBugsFilter>
            """);
  }

  @Test
  void withoutAProjectFilterKeepsSterlingsOnly() {
    String merged = SpotbugsFilterTask.merge(STERLING, null, List.of());

    assertThat(merged).contains("EI_EXPOSE_REP");
    assertThat(merged.split("<Match>", -1)).hasSize(2);
  }

  @Test
  void excludesEachGeneratedClassAndItsNestedClasses() {
    String merged = SpotbugsFilterTask.merge(STERLING, null, List.of("gen.api.OrdersApi"));

    assertThat(merged).contains("<Class name=\"~gen\\.api\\.OrdersApi(\\$.*)?\"/>");
    assertThat("gen.api.OrdersApi").matches("gen\\.api\\.OrdersApi(\\$.*)?");
    assertThat("gen.api.OrdersApi$Builder").matches("gen\\.api\\.OrdersApi(\\$.*)?");
    assertThat("gen.api.OrdersApiImpl").doesNotMatch("gen\\.api\\.OrdersApi(\\$.*)?");
  }

  @Test
  void excludesAGeneratedClassNamedWithADollarSign() {
    String merged = SpotbugsFilterTask.merge(STERLING, null, List.of("app.$AutoValue_Foo"));

    String regex = "app\\.\\$AutoValue_Foo(\\$.*)?";
    assertThat(merged).contains("<Class name=\"~" + regex + "\"/>");
    assertThat("app.$AutoValue_Foo").matches(regex);
    assertThat("app.$AutoValue_Foo$Builder").matches(regex);
    assertThat("app.$AutoValue_FooBar").doesNotMatch(regex);
  }

  @Test
  void readsAProjectFilterInTheEncodingItDeclares() throws IOException {
    // \u00fc is one byte in ISO-8859-1, and not a UTF-8 sequence.
    Path latin1 =
        Files.write(
            dir.resolve("exclude.xml"),
            """
            <?xml version="1.0" encoding="ISO-8859-1"?>
            <!-- M\u00fcller's exclusions -->
            <FindBugsFilter>
              <Match>
                <Class name="app.Gr\u00fc\u00dfe"/>
              </Match>
            </FindBugsFilter>
            """
                .getBytes(StandardCharsets.ISO_8859_1));

    assertThat(SpotbugsFilterTask.merge(STERLING, latin1, List.of()))
        .contains("<Class name=\"app.Gr\u00fc\u00dfe\"/>");
  }

  @Test
  void aProjectFilterInAnotherEncodingThanItDeclaresIsNamed() throws IOException {
    // No declaration: XML is then UTF-8, and a lone Latin-1 byte isn't valid UTF-8.
    Path undeclared =
        Files.write(
            dir.resolve("exclude.xml"),
            "<FindBugsFilter><!-- M\u00fcller --></FindBugsFilter>"
                .getBytes(StandardCharsets.ISO_8859_1));

    assertThatThrownBy(() -> SpotbugsFilterTask.merge(STERLING, undeclared, List.of()))
        .isInstanceOf(GradleException.class)
        .hasMessageStartingWith(
            "sterling.spotbugs.excludeFilter (" + undeclared + ") isn't valid XML");
  }

  @Test
  void rejectsDocumentTypeDeclarations() throws IOException {
    String withEntity =
        """
        <?xml version="1.0"?>
        <!DOCTYPE FindBugsFilter [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
        <FindBugsFilter><Match><Class name="&secret;"/></Match></FindBugsFilter>
        """;

    Path file = filter(withEntity);

    assertThatThrownBy(() -> SpotbugsFilterTask.merge(STERLING, file, List.of()))
        .isInstanceOf(GradleException.class)
        .hasMessageStartingWith("sterling.spotbugs.excludeFilter (" + file + ") isn't valid XML");
  }

  @Test
  void rejectsAnotherRootElement() throws IOException {
    Path file = filter("<Filters/>");

    assertThatThrownBy(() -> SpotbugsFilterTask.merge(STERLING, file, List.of()))
        .isInstanceOf(GradleException.class)
        .hasMessage(
            "sterling.spotbugs.excludeFilter ("
                + file
                + ") must have a <FindBugsFilter> root element, not <Filters>.");
  }

  @Test
  void aProjectFilterThatCantBeReadIsNamed() {
    Path missing = dir.resolve("missing.xml");

    assertThatThrownBy(() -> SpotbugsFilterTask.merge(STERLING, missing, List.of()))
        .isInstanceOf(UncheckedIOException.class)
        .hasMessageStartingWith("Couldn't read " + missing + ": ");
  }
}
