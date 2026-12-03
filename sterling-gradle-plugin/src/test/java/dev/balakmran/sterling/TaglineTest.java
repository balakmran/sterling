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
    Matcher description =
        Pattern.compile("(?m)^site_description = \"(.*)\"$")
            .matcher(read(Path.of(System.getProperty("sterling.zensical"))));

    assertThat(description.find()).describedAs("site_description in zensical.toml").isTrue();
    assertThat(description.group(1)).isEqualTo(DESCRIPTION);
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
