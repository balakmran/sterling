package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * The arithmetic of new-code coverage over arbitrary JaCoCo reports and changed lines: counts stay
 * within their totals, a share below the threshold is never reported as meeting it, the changed
 * lines with a miss are listed whole and in order, and more coverage or more changed lines never
 * moves a total the wrong way.
 */
class NewCodeCoveragePropertyTest {
  /** One {@code <line>} of a report, and whether the change touches it. */
  private record Line(int nr, long mi, long ci, long mb, long cb, boolean changed) {}

  /**
   * One {@code <sourcefile>}.
   *
   * @param mapped whether the repository has the file; if not, it is skipped
   * @param touched whether the change has any line in the file
   */
  private record Source(String name, boolean mapped, boolean touched, List<Line> lines) {}

  private record Pkg(String name, List<Source> sources) {}

  /** What the measure should find, worked out from the report's model alone. */
  private record Expected(
      long coveredInstructions,
      long totalInstructions,
      long coveredBranches,
      long totalBranches,
      List<String> uncovered) {}

  @Property(tries = 1000)
  void countsStayWithinTheirTotals(@ForAll("reports") List<Pkg> report) throws Exception {
    NewCodeCoverage.Result result = measure(report);

    assertThat(result.coveredInstructions()).isBetween(0L, result.totalInstructions());
    assertThat(result.coveredBranches()).isBetween(0L, result.totalBranches());
    for (NewCodeCoverage.Uncovered line : result.uncovered()) {
      assertThat(line.missedBranches()).isBetween(0L, line.branches());
    }
  }

  @Property(tries = 1000)
  void aShareBelowTheThresholdIsNeverReportedAsMeetingIt(
      @ForAll("reports") List<Pkg> report, @ForAll @IntRange(max = 101) int threshold)
      throws Exception {
    NewCodeCoverage.Result result = measure(report);

    // Exactly: rounding the share down to a tenth never moves it across a whole percent.
    assertThat(result.instructionBelow(threshold))
        .isEqualTo(
            result.totalInstructions() > 0
                && result.coveredInstructions() * 100 < threshold * result.totalInstructions());
    assertThat(result.branchBelow(threshold))
        .isEqualTo(
            result.totalBranches() > 0
                && result.coveredBranches() * 100 < threshold * result.totalBranches());
  }

  @Property(tries = 1000)
  void nothingToMeasureIsBelowNoThreshold(
      @ForAll("reports") List<Pkg> report, @ForAll @IntRange(max = 101) int threshold)
      throws Exception {
    NewCodeCoverage.Result result = measure(report);

    if (result.nothingToMeasure()) {
      assertThat(result.instructionBelow(threshold)).isFalse();
      assertThat(result.branchBelow(threshold)).isFalse();
    }
  }

  @Property(tries = 2000)
  void aPercentageIsTheShareRoundedDownForAnyCounts(
      @ForAll @LongRange(min = 1) long total, @ForAll("fractions") double fraction) {
    long covered = Math.min(total, (long) (fraction * total));

    BigInteger exact =
        BigInteger.valueOf(covered)
            .multiply(BigInteger.valueOf(1000))
            .divide(BigInteger.valueOf(total));
    assertThat(NewCodeCoverage.Result.percent(covered, total))
        .isEqualByComparingTo(new BigDecimal(exact).movePointLeft(1));
  }

  @Property(tries = 1000)
  void theMeasureIsWhatTheReportsChangedLinesHold(@ForAll("reports") List<Pkg> report)
      throws Exception {
    NewCodeCoverage.Result result = measure(report);
    Expected expected = expected(report);

    assertThat(result.coveredInstructions()).isEqualTo(expected.coveredInstructions());
    assertThat(result.totalInstructions()).isEqualTo(expected.totalInstructions());
    assertThat(result.coveredBranches()).isEqualTo(expected.coveredBranches());
    assertThat(result.totalBranches()).isEqualTo(expected.totalBranches());
    // Complete, and in order: path, then line; each pair is in the report once.
    assertThat(result.uncovered().stream().map(u -> u.path() + ":" + u.line()).toList())
        .containsExactlyElementsOf(expected.uncovered());
    assertThat(result.uncovered())
        .isSortedAccordingTo(
            Comparator.comparing(NewCodeCoverage.Uncovered::path)
                .thenComparingInt(NewCodeCoverage.Uncovered::line));
  }

  @Property(tries = 1000)
  void aLineListedTwiceStillKeepsTheListInOrder(@ForAll("reports") List<Pkg> report)
      throws Exception {
    // The same line twice, as a report with two classes in one file would have it.
    List<Pkg> doubled = new ArrayList<>();
    for (Pkg pkg : report) {
      List<Source> sources = new ArrayList<>();
      for (Source source : pkg.sources()) {
        List<Line> lines = new ArrayList<>(source.lines());
        lines.addAll(source.lines());
        sources.add(new Source(source.name(), source.mapped(), source.touched(), lines));
      }
      doubled.add(new Pkg(pkg.name(), sources));
    }

    assertThat(measure(doubled).uncovered())
        .isSortedAccordingTo(
            Comparator.comparing(NewCodeCoverage.Uncovered::path)
                .thenComparingInt(NewCodeCoverage.Uncovered::line));
  }

  @Property(tries = 1000)
  void moreCoverageNeverLowersWhatIsCovered(@ForAll("reports") List<Pkg> report) throws Exception {
    NewCodeCoverage.Result before = measure(report);
    NewCodeCoverage.Result after = measure(withMissesRun(report));

    assertThat(after.totalInstructions()).isEqualTo(before.totalInstructions());
    assertThat(after.totalBranches()).isEqualTo(before.totalBranches());
    assertThat(after.coveredInstructions()).isGreaterThanOrEqualTo(before.coveredInstructions());
    assertThat(after.coveredBranches()).isGreaterThanOrEqualTo(before.coveredBranches());
    assertThat(after.uncovered()).hasSizeLessThanOrEqualTo(before.uncovered().size());
    for (int minimum = 0; minimum <= 100; minimum += 10) {
      if (!before.instructionBelow(minimum)) {
        assertThat(after.instructionBelow(minimum)).isFalse();
      }
      if (!before.branchBelow(minimum)) {
        assertThat(after.branchBelow(minimum)).isFalse();
      }
    }
  }

  @Property(tries = 1000)
  void moreChangedLinesNeverLowerATotal(@ForAll("reports") List<Pkg> report) throws Exception {
    NewCodeCoverage.Result before = measure(report);
    NewCodeCoverage.Result after = measure(withMoreLinesChanged(report));

    assertThat(after.totalInstructions()).isGreaterThanOrEqualTo(before.totalInstructions());
    assertThat(after.totalBranches()).isGreaterThanOrEqualTo(before.totalBranches());
    assertThat(after.coveredInstructions()).isGreaterThanOrEqualTo(before.coveredInstructions());
    assertThat(after.coveredBranches()).isGreaterThanOrEqualTo(before.coveredBranches());
    assertThat(after.uncovered()).containsAll(before.uncovered());
  }

  // The report as JaCoCo writes it, parsed as the task does; the repository maps a file when
  // the model says so, and the change holds each touched file's changed lines.
  private static NewCodeCoverage.Result measure(List<Pkg> report) throws IOException, SAXException {
    Element root =
        Xml.strictBuilder()
            .parse(new InputSource(new StringReader(xml(report))))
            .getDocumentElement();
    Map<String, SortedSet<Integer>> changed = new TreeMap<>();
    for (Pkg pkg : report) {
      for (Source source : pkg.sources()) {
        if (source.mapped() && source.touched()) {
          SortedSet<Integer> lines = new TreeSet<>();
          // A changed line the report has nothing for, as a comment or an import has.
          lines.add(1000);
          source.lines().stream().filter(Line::changed).forEach(line -> lines.add(line.nr()));
          changed.put(path(pkg, source), lines);
        }
      }
    }
    Function<String, @Nullable String> repositoryPath =
        relative -> unmapped(report).contains(relative) ? null : "src/main/java/" + relative;
    return NewCodeCoverage.measure(root, changed, repositoryPath);
  }

  private static List<String> unmapped(List<Pkg> report) {
    List<String> names = new ArrayList<>();
    for (Pkg pkg : report) {
      for (Source source : pkg.sources()) {
        if (!source.mapped()) {
          names.add(relative(pkg, source));
        }
      }
    }
    return names;
  }

  private static String relative(Pkg pkg, Source source) {
    return pkg.name().isEmpty() ? source.name() : pkg.name() + "/" + source.name();
  }

  private static String path(Pkg pkg, Source source) {
    return "src/main/java/" + relative(pkg, source);
  }

  private static String xml(List<Pkg> report) {
    StringBuilder xml = new StringBuilder("<report name=\"consumer\">");
    for (Pkg pkg : report) {
      xml.append("<package name=\"").append(pkg.name()).append("\">");
      for (Source source : pkg.sources()) {
        xml.append("<sourcefile name=\"").append(source.name()).append("\">");
        for (Line line : source.lines()) {
          xml.append(
              "<line nr=\"%d\" mi=\"%d\" ci=\"%d\" mb=\"%d\" cb=\"%d\"/>"
                  .formatted(line.nr(), line.mi(), line.ci(), line.mb(), line.cb()));
        }
        xml.append("</sourcefile>");
      }
      xml.append("</package>");
    }
    return xml.append("</report>").toString();
  }

  private static Expected expected(List<Pkg> report) {
    long coveredInstructions = 0;
    long totalInstructions = 0;
    long coveredBranches = 0;
    long totalBranches = 0;
    List<String> uncovered = new ArrayList<>();
    for (Pkg pkg : report) {
      for (Source source : pkg.sources()) {
        if (!source.mapped() || !source.touched()) {
          continue;
        }
        for (Line line : source.lines()) {
          if (!line.changed()) {
            continue;
          }
          coveredInstructions += line.ci();
          totalInstructions += line.mi() + line.ci();
          coveredBranches += line.cb();
          totalBranches += line.mb() + line.cb();
          if (line.mi() > 0 || line.mb() > 0) {
            uncovered.add(path(pkg, source) + ":" + line.nr());
          }
        }
      }
    }
    uncovered.sort(
        Comparator.comparing((String key) -> key.substring(0, key.lastIndexOf(':')))
            .thenComparingInt(key -> Integer.parseInt(key.substring(key.lastIndexOf(':') + 1))));
    return new Expected(
        coveredInstructions, totalInstructions, coveredBranches, totalBranches, uncovered);
  }

  // Every missed instruction on an even line and branch on a line divisible by three now runs.
  private static List<Pkg> withMissesRun(List<Pkg> report) {
    return transform(
        report,
        line ->
            new Line(
                line.nr(),
                line.nr() % 2 == 0 ? 0 : line.mi(),
                line.nr() % 2 == 0 ? line.ci() + line.mi() : line.ci(),
                line.nr() % 3 == 0 ? 0 : line.mb(),
                line.nr() % 3 == 0 ? line.cb() + line.mb() : line.cb(),
                line.changed()));
  }

  private static List<Pkg> withMoreLinesChanged(List<Pkg> report) {
    return transform(
        report,
        line ->
            new Line(
                line.nr(),
                line.mi(),
                line.ci(),
                line.mb(),
                line.cb(),
                line.changed() || line.nr() % 2 == 1));
  }

  private static List<Pkg> transform(List<Pkg> report, Function<Line, Line> change) {
    return report.stream()
        .map(pkg ->
            new Pkg(
                pkg.name(),
                pkg.sources().stream()
                    .map(source ->
                        new Source(
                            source.name(),
                            source.mapped(),
                            source.touched(),
                            source.lines().stream().map(change).toList()))
                    .toList()))
        .toList();
  }

  @Provide
  Arbitrary<Double> fractions() {
    // The ends and the middle, where a count lands on a threshold or just under it.
    return Arbitraries.frequencyOf(
        Tuple.of(1, Arbitraries.just(0.0)),
        Tuple.of(1, Arbitraries.just(1.0)),
        Tuple.of(6, Arbitraries.doubles().between(0.0, 1.0)));
  }

  @Provide
  Arbitrary<List<Pkg>> reports() {
    return Arbitraries.of("", "app", "app/util", "org/x")
        .list()
        .uniqueElements()
        .ofMaxSize(3)
        .flatMap(
            names -> sources().list().ofSize(names.size()).map(all -> zip(names, all, Pkg::new)));
  }

  private static Arbitrary<List<Source>> sources() {
    return Arbitraries.of("A.java", "B.java", "C.java")
        .list()
        .uniqueElements()
        .ofMaxSize(3)
        .flatMap(names ->
            Combinators.combine(
                    Arbitraries.of(true, true, false), Arbitraries.of(true, true, false), lines())
                .as(Tuple::of)
                .list()
                .ofSize(names.size())
                .map(parts ->
                    zip(
                        names,
                        parts,
                        (name, part) -> new Source(name, part.get1(), part.get2(), part.get3()))));
  }

  private static Arbitrary<List<Line>> lines() {
    return Arbitraries.integers()
        .between(1, 40)
        .list()
        .uniqueElements()
        .ofMaxSize(10)
        .flatMap(numbers ->
            Combinators.combine(count(), count(), count(), count(), Arbitraries.of(true, false))
                .as(Tuple::of)
                .list()
                .ofSize(numbers.size())
                .map(counts ->
                    zip(
                        numbers,
                        counts,
                        (nr, c) ->
                            new Line(nr, c.get1(), c.get2(), c.get3(), c.get4(), c.get5()))));
  }

  // Mostly small, and sometimes large enough that sums need a long.
  private static Arbitrary<Long> count() {
    return Arbitraries.frequencyOf(
        Tuple.of(3, Arbitraries.just(0L)),
        Tuple.of(5, Arbitraries.longs().between(1, 6)),
        Tuple.of(1, Arbitraries.longs().between(1, 1_000_000_000_000L)));
  }

  private static <A, B, R> List<R> zip(List<A> first, List<B> second, BiFunction<A, B, R> combine) {
    List<R> zipped = new ArrayList<>();
    for (int i = 0; i < first.size(); i++) {
      zipped.add(combine.apply(first.get(i), second.get(i)));
    }
    return zipped;
  }
}
