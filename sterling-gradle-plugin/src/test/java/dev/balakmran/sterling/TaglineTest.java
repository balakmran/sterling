package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The Plugin Portal description is the tagline everywhere Sterling describes itself. */
class TaglineTest {
  private static final String DESCRIPTION = System.getProperty("sterling.description");

  @Test
  void readmeOpensWithTheDescription() {
    assertThat(lineAfterTitle(Path.of(System.getProperty("sterling.readme"))))
        .isEqualTo(DESCRIPTION);
  }

  @Test
  void guideHomeOpensWithTheDescription() {
    assertThat(lineAfterTitle(Path.of(System.getProperty("sterling.guide"), "index.md")))
        .isEqualTo(DESCRIPTION);
  }

  @Test
  void siteDescriptionIsTheDescription() {
    assertThat(setting("site_description")).isEqualTo(DESCRIPTION);
  }

  @Test
  void homeTitleIsSterlingAndTheHerosTitle() {
    assertThat(setting("home_title")).isEqualTo("Sterling: " + lowerFirst(heroTitle(hero())));
  }

  @Test
  void homeDescriptionOpensWithTheHeadline() {
    assertThat(setting("index")).startsWith(headline() + ": ");
  }

  @Test
  void heroRepeatsTheDescription() {
    String hero = hero();
    Matcher lead = Pattern.compile("(?s)<p class=\"sterling-hero__lead\">(.*?)</p>").matcher(hero);

    assertThat(lead.find()).describedAs("the hero's lead").isTrue();
    assertThat(headline()).startsWith(heroTitle(hero));
    assertThat(lead.group(1).replaceAll("<[^>]+>", "").replaceAll("\\s+", " ").trim())
        .isEqualTo(DESCRIPTION.substring(headline().length() + 2));
  }

  @Test
  void agentPluginCallsSterlingByTheHeadline() {
    Path plugin = Path.of(System.getProperty("sterling.agentPlugins"), "sterling");
    String gate = headline().substring("One ".length());

    for (Path manifest :
        new Path[] {
          plugin.resolve("plugin.json"),
          plugin.resolve(".claude-plugin/plugin.json"),
          plugin.resolve(".codex-plugin/plugin.json")
        }) {
      assertThat(read(manifest)).describedAs("%s", manifest).contains("Sterling, the " + gate);
    }
    assertThat(read(plugin.resolve(".codex-plugin/plugin.json")))
        .contains("Sterling, the " + gate.substring(0, gate.indexOf(" 21+")));
  }

  @Test
  void claudeMdOpensWithTheDescription() {
    assertThat(lineAfterTitle(Path.of(System.getProperty("sterling.claude"))))
        .isEqualTo(DESCRIPTION);
  }

  @Test
  void packageJavadocStartsWithTheDescription() {
    String javadoc = read(Path.of(System.getProperty("sterling.packageInfo")));
    // Joins the comment's lines: drops each leading " * " and collapses the line breaks.
    String text = javadoc.replaceAll("(?m)^\\s*/?\\*+/?\\s?", "").replaceAll("\\s+", " ").trim();

    assertThat(text).startsWith(DESCRIPTION);
  }

  // The tagline up to its colon, such as "One code-quality gate for Java 21+ Gradle builds".
  private static String headline() {
    return DESCRIPTION.substring(0, DESCRIPTION.indexOf(':'));
  }

  private static String lowerFirst(String text) {
    return Character.toLowerCase(text.charAt(0)) + text.substring(1);
  }

  private static String hero() {
    return read(Path.of(System.getProperty("sterling.guide"), "overrides", "main.html"));
  }

  private static String heroTitle(String hero) {
    Matcher title = Pattern.compile("<h1 id=\"sterling-hero-title\">(.*?)</h1>").matcher(hero);
    assertThat(title.find()).describedAs("the hero's title").isTrue();
    return title.group(1);
  }

  // A one-line string setting in zensical.toml, such as home_title or a page's description.
  private static String setting(String key) {
    Matcher value =
        Pattern.compile("(?m)^" + Pattern.quote(key) + " = \"(.*)\"$")
            .matcher(read(Path.of(System.getProperty("sterling.zensical"))));

    assertThat(value.find()).describedAs("%s in zensical.toml", key).isTrue();
    return value.group(1);
  }

  // The first line after the "# Sterling" title that's neither blank, an image nor a badge.
  private static String lineAfterTitle(Path file) {
    return read(file)
        .lines()
        .skip(1)
        .filter(line -> !line.isBlank() && !line.startsWith("![") && !line.startsWith("[!["))
        .findFirst()
        .orElse("");
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
