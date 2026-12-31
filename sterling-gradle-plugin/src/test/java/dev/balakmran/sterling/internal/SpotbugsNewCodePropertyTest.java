package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * Which SpotBugs findings are on new code, over arbitrary findings and changes: an untouched file
 * has none, a file changed throughout has nothing else, a changed line that a finding names makes
 * it new, and changing more lines never hides a finding.
 */
class SpotbugsNewCodePropertyTest {
  private static final int LAST = 30;

  /** A range of lines in the finding's file. */
  private record Range(int start, int end) {
    String xml() {
      return "<SourceLine start=\"%d\" end=\"%d\" sourcepath=\"a/B.java\"/>".formatted(start, end);
    }
  }

  /**
   * A finding.
   *
   * @param type the class's lines, always there
   * @param methods the methods it names, one at most
   * @param own the lines it gives itself
   */
  private record Bug(Range type, List<Range> methods, List<Range> own) {
    String xml() {
      return "<BugInstance type=\"X\"><Class primary=\"true\">"
          + type.xml()
          + "</Class>"
          + methods.stream()
              .map(method -> "<Method primary=\"true\">" + method.xml() + "</Method>")
              .collect(Collectors.joining())
          + own.stream().map(Range::xml).collect(Collectors.joining())
          + "</BugInstance>";
    }
  }

  private static Path dir = Path.of("");

  @BeforeContainer
  static void aSource() throws IOException {
    dir = Files.createTempDirectory("sterling-new-code");
    Files.createDirectories(dir.resolve("src/a"));
    Files.writeString(dir.resolve("src/a/B.java"), "");
  }

  @AfterContainer
  static void clean() throws IOException {
    try (var files = Files.walk(dir)) {
      files
          .sorted(java.util.Comparator.reverseOrder())
          .forEach(file -> {
            try {
              Files.delete(file);
            } catch (IOException e) {
              throw new UncheckedIOException(e);
            }
          });
    }
  }

  @Property(tries = 500)
  void anUntouchedFileHasNoNewFinding(@ForAll("bugs") Bug bug) throws Exception {
    assertThat(isNew(bug, new TreeSet<>())).isFalse();
  }

  @Property(tries = 500)
  void everyFindingInAFileChangedThroughoutIsNew(@ForAll("bugs") Bug bug) throws Exception {
    assertThat(isNew(bug, lines(1, LAST))).isTrue();
  }

  @Property(tries = 500)
  void aChangeToAnyLineTheFindingGivesItselfMakesItNew(
      @ForAll("bugs") Bug bug, @ForAll("lineNumbers") int line) throws Exception {
    // The class's own range isn't more precise than the class, so it doesn't count as the
    // finding's.
    boolean named =
        bug.own().stream()
            .anyMatch(r -> !r.equals(bug.type()) && r.start() <= line && line <= r.end());

    if (named) {
      assertThat(isNew(bug, lines(line, line))).isTrue();
    }
  }

  @Property(tries = 500)
  void changingMoreLinesNeverHidesAFinding(
      @ForAll("bugs") Bug bug,
      @ForAll("changes") SortedSet<Integer> some,
      @ForAll("changes") SortedSet<Integer> more)
      throws Exception {
    SortedSet<Integer> all = new TreeSet<>(some);
    all.addAll(more);

    if (isNew(bug, some)) {
      assertThat(isNew(bug, all)).isTrue();
    }
  }

  @Provide
  Arbitrary<Bug> bugs() {
    return Combinators.combine(ranges(), ranges().list().ofMaxSize(1), ranges().list().ofMaxSize(3))
        .as(Bug::new);
  }

  @Provide
  Arbitrary<Integer> lineNumbers() {
    return Arbitraries.integers().between(1, LAST);
  }

  @Provide
  Arbitrary<SortedSet<Integer>> changes() {
    return lineNumbers().set().ofMaxSize(5).map(TreeSet::new);
  }

  private Arbitrary<Range> ranges() {
    return Combinators.combine(lineNumbers(), lineNumbers())
        .as((a, b) -> new Range(Math.min(a, b), Math.max(a, b)));
  }

  private static SortedSet<Integer> lines(int first, int last) {
    return IntStream.rangeClosed(first, last)
        .boxed()
        .collect(Collectors.toCollection(TreeSet::new));
  }

  private static boolean isNew(Bug bug, SortedSet<Integer> changed)
      throws IOException, SAXException {
    Map<String, SortedSet<Integer>> byFile =
        changed.isEmpty() ? Map.of() : Map.of("src/a/B.java", changed);
    return new SpotbugsNewCode(
            new ChangedLines.Result("1a2b3c4d", dir.toFile(), byFile, Map.of(), Map.of()),
            List.of(dir.resolve("src").toFile()))
        .isNew(element(bug));
  }

  private static Element element(Bug bug) throws IOException, SAXException {
    return Xml.strictBuilder()
        .parse(new InputSource(new StringReader(bug.xml())))
        .getDocumentElement();
  }
}
