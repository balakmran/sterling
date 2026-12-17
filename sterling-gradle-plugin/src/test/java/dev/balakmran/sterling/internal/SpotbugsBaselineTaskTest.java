package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

class SpotbugsBaselineTaskTest {
  @TempDir Path dir;

  private List<Element> bugs(String bugs) throws IOException {
    File xml = dir.resolve("raw.xml").toFile();
    Files.writeString(
        xml.toPath(),
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<BugCollection version=\"4.10.5\" timestamp=\"1765000000000\">\n"
            + "<Project projectName=\"app\"><Jar>/abs/build/classes/java/main</Jar></Project>\n"
            + bugs
            + "<FindBugsSummary total_bugs=\"2\"/>\n"
            + "</BugCollection>\n");
    return Xml.children(Xml.parseReport(xml, "SpotBugs").getDocumentElement(), "BugInstance");
  }

  private static String bug(String type, String className, String hash) {
    return """
    <BugInstance type="%s" priority="1" instanceHash="%s" rank="5">
      <ShortMessage>Short &amp; "quoted" &lt;text&gt;</ShortMessage>
      <Class classname="%s" primary="true">
        <SourceLine classname="%s" start="3" end="9" sourcepath="app/X.java"/>
      </Class>
    </BugInstance>
    """
        .formatted(type, hash, className, className);
  }

  @Test
  void keepsOnlyTheFindingsSortedWithSortedAttributesOnePerLine() throws IOException {
    String rendered =
        SpotbugsBaselineTask.render(
            bugs(
                bug("NP_ALWAYS_NULL", "app.Two", "b")
                    + bug("NP_ALWAYS_NULL", "app.One", "a")
                    + bug("DM_EXIT", "app.Two", "c")));

    assertThat(rendered)
        .isEqualTo(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <BugCollection>
              <BugInstance instanceHash="c" priority="1" rank="5" type="DM_EXIT">
                <ShortMessage>Short &amp; "quoted" &lt;text&gt;</ShortMessage>
                <Class classname="app.Two" primary="true">
                  <SourceLine classname="app.Two" end="9" sourcepath="app/X.java" start="3"/>
                </Class>
              </BugInstance>
              <BugInstance instanceHash="a" priority="1" rank="5" type="NP_ALWAYS_NULL">
                <ShortMessage>Short &amp; "quoted" &lt;text&gt;</ShortMessage>
                <Class classname="app.One" primary="true">
                  <SourceLine classname="app.One" end="9" sourcepath="app/X.java" start="3"/>
                </Class>
              </BugInstance>
              <BugInstance instanceHash="b" priority="1" rank="5" type="NP_ALWAYS_NULL">
                <ShortMessage>Short &amp; "quoted" &lt;text&gt;</ShortMessage>
                <Class classname="app.Two" primary="true">
                  <SourceLine classname="app.Two" end="9" sourcepath="app/X.java" start="3"/>
                </Class>
              </BugInstance>
            </BugCollection>
            """);
  }

  @Test
  void carriageReturnsNeverReachTheFile() throws IOException {
    String bug =
        bug("DM_EXIT", "app.One", "a")
            .replace("Short &amp;", "Two&#13;&#10;lines &amp;")
            .replace("rank=\"5\"", "rank=\"5\" note=\"x&#13;y\"");

    String rendered = SpotbugsBaselineTask.render(bugs(bug));

    assertThat(rendered)
        .doesNotContain("\r")
        .contains("<ShortMessage>Two\nlines &amp;")
        .contains("note=\"x&#13;y\"");
  }

  @Test
  void noFindingsWriteAnEmptyCollection() {
    assertThat(SpotbugsBaselineTask.render(List.of()))
        .isEqualTo("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<BugCollection/>\n");
  }

  @Test
  void withoutABaselineItFailsNamingTheSetting() {
    Project project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();

    assertThatThrownBy(
            () -> SpotbugsBaselineTask.requireBaseline(project.getObjects().fileProperty()))
        .isInstanceOf(GradleException.class)
        .hasMessageContaining("spotbugs { baselineFile = file(\"config/spotbugs/baseline.xml\") }");
  }

  @Test
  void findingsOfOneTypeAreOrderedByTheirPrimaryClassNotByAnotherClassNamedFirst()
      throws IOException {
    String later =
        """
        <BugInstance type="T" priority="1" instanceHash="a" rank="5">
          <Class classname="app.A"/>
          <Class classname="app.Z" primary="true"/>
        </BugInstance>
        """;
    String earlier =
        """
        <BugInstance type="T" priority="1" instanceHash="z" rank="5">
          <Class classname="app.Y"/>
          <Class classname="app.M" primary="true"/>
        </BugInstance>
        """;

    String rendered = SpotbugsBaselineTask.render(bugs(later + earlier));

    assertThat(rendered.indexOf("app.M\"")).isLessThan(rendered.indexOf("app.Z\""));
  }
}
