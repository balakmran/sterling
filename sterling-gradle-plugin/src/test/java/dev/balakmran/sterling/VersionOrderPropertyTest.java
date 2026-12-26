package dev.balakmran.sterling;

import static dev.balakmran.sterling.CveMatching.ORDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.From;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import net.jqwik.api.constraints.Size;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * fix-cves' version order is a total order, as sorting releases and matching the advisories' ranges
 * need, and puts pre-releases before their release. It agrees with Maven's own, outside the few
 * spellings where the two differ: three where Maven's order isn't transitive, and two where it is
 * and Scan reads the same tokens differently.
 */
class VersionOrderPropertyTest {
  @Property(tries = 2000)
  void aVersionEqualsItself(@ForAll("versions") String version) {
    assertThat(ORDER.compare(version, version)).isZero();
  }

  @Property(tries = 2000)
  void swappingTwoVersionsReversesTheirOrder(
      @ForAll("versions") String a, @ForAll("versions") String b) {
    assertThat(Integer.signum(ORDER.compare(b, a))).isEqualTo(-Integer.signum(ORDER.compare(a, b)));
  }

  // Sorted by a consistent order, every pair is in order: a cycle such as a < b < c < a can't be.
  // And two equal versions compare alike with every other: no a = b, b = c but a < c.
  @Property(tries = 1000)
  void sortedVersionsAreInOrderPairByPair(
      @ForAll @Size(min = 2, max = 12) List<@From("versionsOftenEqual") String> versions) {
    List<String> sorted = new ArrayList<>(versions);
    sorted.sort(ORDER);
    for (int i = 0; i < sorted.size(); i++) {
      for (int j = i + 1; j < sorted.size(); j++) {
        String a = sorted.get(i);
        String b = sorted.get(j);
        assertThat(ORDER.compare(a, b))
            .describedAs("%s then %s, sorted from %s", a, b, versions)
            .isNotPositive();
        if (ORDER.compare(a, b) == 0) {
          for (String other : sorted) {
            assertThat(Integer.signum(ORDER.compare(a, other)))
                .describedAs("%s = %s, against %s", a, b, other)
                .isEqualTo(Integer.signum(ORDER.compare(b, other)));
          }
        }
      }
    }
  }

  @Property(tries = 2000)
  void equalVersionsCompareAlikeWithAnyOther(
      @ForAll("respellings") List<String> equal, @ForAll("versions") String other) {
    assertThat(ORDER.compare(equal.get(0), equal.get(1))).isZero();
    assertThat(Integer.signum(ORDER.compare(equal.get(0), other)))
        .isEqualTo(Integer.signum(ORDER.compare(equal.get(1), other)));
  }

  @Property(tries = 1000)
  void aPreReleaseComesBeforeItsReleaseAndAServicePackAfter(
      @ForAll("releases") String release,
      @ForAll("preReleases") String qualifier,
      @ForAll("separators") String separator) {
    String early = release + separator + qualifier;

    assertThat(CveMatching.isEarly(early)).isTrue();
    assertThat(CveMatching.isEarly(release)).isFalse();
    assertThat(ORDER.compare(early, release)).isNegative();
    assertThat(ORDER.compare(release + "-sp1", release)).isPositive();
  }

  // Unicode digits among them: they used to fail the scan.
  @Property(tries = 2000)
  void anyTextIsOrderedWithoutFailing(@ForAll("text") String a, @ForAll("text") String b) {
    assertThatCode(
            () -> {
              ORDER.compare(a, b);
              CveMatching.isEarly(a);
              CveMatching.suits(a, b);
              CveMatching.jump(a, b);
            })
        .doesNotThrowAnyException();
    assertThat(ORDER.compare(a, a)).isZero();
  }

  // The pairs are generated without the divergences, not discarded after: a property that rejects
  // too many of its tries fails with a seed that happens to produce them.
  @Property(tries = 2000)
  void theOrderMatchesMavensOutsideItsKnownDivergences(
      @ForAll("pairsWithoutDivergence") Tuple.Tuple2<String, String> pair) {
    String a = pair.get1();
    String b = pair.get2();

    assertThat(Integer.signum(ORDER.compare(a, b)))
        .describedAs("%s against %s", a, b)
        .isEqualTo(Integer.signum(maven(a).compareTo(maven(b))));
  }

  // Where the divergence is Maven's, its own order runs in a circle: each of a, b and c is less
  // than
  // the next. No total order, Scan's included, could agree with it.
  @Example
  void mavensOrderIsNotTransitiveWhereWeSayItIsNot() {
    for (List<String> circle :
        List.of(
            List.of("1.foo.5", "1-alpha", "1"),
            List.of("1-0-alpha", "1", "1-foo"),
            List.of("2-.rc", "2", "2-foo"))) {
      for (int i = 0; i < circle.size(); i++) {
        String from = circle.get(i);
        String to = circle.get((i + 1) % circle.size());
        assertThat(maven(from)).describedAs("%s then %s", from, to).isLessThan(maven(to));
      }
    }
  }

  // A divergence Maven fixes, or a rule that excludes more than it must, shows up here.
  @Example
  void eachDivergenceIsRealAndItsExampleIsExcluded() {
    for (Divergence divergence : DIVERGENCES) {
      String a = divergence.a();
      String b = divergence.b();
      assertThat(divergence.applies().test(a, b)).describedAs(divergence.name()).isTrue();
      assertThat(Integer.signum(ORDER.compare(a, b)))
          .describedAs("%s: %s against %s, as %s", divergence.name(), a, b, divergence.reason())
          .isNotEqualTo(Integer.signum(maven(a).compareTo(maven(b))));
    }
  }

  private static final Pattern DOTTED_QUALIFIER = pattern("\\.[a-z]+[.\\-_]");
  private static final Pattern RELEASE_WORD =
      pattern("(?<![a-z])(?:ga|final|release)(?=[.\\-_0-9])");
  private static final Pattern ZERO_THEN_QUALIFIER =
      pattern("(?:[\\-_]|[a-z])(?:0+[.\\-_])*0+[.\\-_]?[a-z]");
  private static final Pattern EMPTY = pattern("^[.\\-_]|[.\\-_][.\\-_]|[.\\-_]$");
  private static final Pattern NULL_VERSION = pattern("(?:(?:0++|ga|final|release)[.\\-_]?)*");

  private static Pattern pattern(String regex) {
    return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
  }

  private static boolean found(Pattern pattern, String a, String b) {
    return pattern.matcher(a).find() || pattern.matcher(b).find();
  }

  private static boolean startsWithNumber(String version) {
    return !version.isEmpty() && version.charAt(0) >= '0' && version.charAt(0) <= '9';
  }

  // Zeros and release words only: Maven reads such a version as nothing at all.
  private static boolean isNull(String version) {
    return NULL_VERSION.matcher(version).matches();
  }

  // Maven reads "_" as part of a word; the scan reads it as "-", as esapi's 2.0_rc9 needs.
  private static ComparableVersion maven(String version) {
    return new ComparableVersion(version.replace('_', '-'));
  }

  /**
   * Where Scan's order and Maven's {@code ComparableVersion} differ on the generated versions.
   *
   * <p>In three of them Maven's order isn't transitive: 1.foo.5, 1-0-alpha and 2-.rc each sit in a
   * circle of three versions (see {@code mavensOrderIsNotTransitiveWhereWeSayItIsNot}), which no
   * total order can follow. In the other two, a leading qualifier against a null version and a
   * release word with more after it, Maven's order is consistent: they are choices Scan makes in
   * reading the version as flat tokens where Maven reads nested lists. Scan keeps its own order for
   * all five: none looks like a mistake in it, each was found by comparing millions of generated
   * pairs, no pair outside them was found to disagree, and real versions rarely spell any of them.
   *
   * @param name what the versions have in common
   * @param reason how the two orders differ
   * @param applies whether a pair of versions has it
   * @param a the first of a pair that shows it
   * @param b the second
   */
  private record Divergence(
      String name, String reason, BiPredicate<String, String> applies, String a, String b) {}

  private static final List<Divergence> DIVERGENCES =
      List.of(
          new Divergence(
              "a leading qualifier against a null version",
              "Maven reads a null version (0, 0.0, ga) as nothing, so a leading qualifier that it"
                  + " doesn't know, such as v in v1, comes after it; Scan puts every version that"
                  + " starts with a qualifier before every number.",
              (a, b) -> (!startsWithNumber(a) || !startsWithNumber(b)) && (isNull(a) || isNull(b)),
              "v1",
              "0"),
          new Divergence(
              "a dotted qualifier with more after it",
              "Maven isn't transitive here: a qualifier after a dot and followed by more, as in"
                  + " 1.foo.5, comes before 1-alpha, which comes before 1, which comes before"
                  + " 1.foo.5. Scan ranks 1.foo.5 as it does 1-foo, after 1.",
              (a, b) -> found(DOTTED_QUALIFIER, a, b),
              "1.foo.5",
              "1-alpha"),
          new Divergence(
              "a release word with more after it",
              "Maven puts a release word (ga, final, release) followed by more, as in 1-final-1,"
                  + " after 1-foo and 1-sp; Scan ranks the word as the release it is, before both.",
              (a, b) -> found(RELEASE_WORD, a, b),
              "1-final-1",
              "1-foo"),
          new Divergence(
              "a zero before a qualifier",
              "Maven isn't transitive here: 1-0-alpha comes before 1, which comes before 1-foo,"
                  + " which comes before 1-0-alpha. Scan keeps the zero as a level of its own, so"
                  + " 1 = 1-0 and both come before 1-0-alpha.",
              (a, b) -> found(ZERO_THEN_QUALIFIER, a, b),
              "1-0-alpha",
              "1"),
          new Divergence(
              "an empty level",
              "Maven isn't transitive here: 2-.rc comes before 2, which comes before 2-foo, which"
                  + " comes before 2-.rc. Scan counts a level with nothing in it, as in 2-.rc or a"
                  + " trailing dot, as 0, so 2-.rc follows 2.",
              (a, b) -> found(EMPTY, a, b),
              "2",
              "2-.rc"));

  private static boolean noDivergence(String a, String b) {
    return DIVERGENCES.stream().noneMatch(divergence -> divergence.applies().test(a, b));
  }

  // Filtering the arbitrary retries inside it; a property's own Assume would count each miss.
  @Provide
  Arbitrary<Tuple.Tuple2<String, String>> pairsWithoutDivergence() {
    return Combinators.combine(versions(), versions())
        .as(Tuple::of)
        .filter(pair -> noDivergence(pair.get1(), pair.get2()));
  }

  @Example
  void mavenExamplesAreOrdered() {
    List<String> ascending =
        List.of(
            "1-alpha-1",
            "1-a2",
            "1-beta1",
            "1-milestone-1",
            "1-rc1",
            "1-SNAPSHOT",
            "1",
            "1-sp",
            "1-foo",
            "1-1",
            "1.0.1",
            "1.1",
            "1.10",
            "2");
    for (int i = 1; i < ascending.size(); i++) {
      assertThat(ORDER.compare(ascending.get(i - 1), ascending.get(i)))
          .describedAs("%s < %s", ascending.get(i - 1), ascending.get(i))
          .isNegative();
    }
    for (String same : List.of("1.0", "1.0.0", "1-0", "1.ga", "1.Final", "1-release", "1_0")) {
      assertThat(ORDER.compare(same, "1")).describedAs(same).isZero();
    }
    assertThat(ORDER.compare("1.0.0.RC1", "1-rc1")).isZero();
    assertThat(ORDER.compare("1-cr1", "1-rc1")).isZero();
  }

  // Random versions, and spellings of 1.0 often enough that equal pairs meet in one list.
  @Provide
  Arbitrary<String> versionsOftenEqual() {
    return Arbitraries.frequencyOf(
        Tuple.of(3, versions()),
        Tuple.of(1, Arbitraries.of("1", "1.0", "1.0.0", "1-ga", "1.0.FINAL", "1.0-release")));
  }

  @Provide
  Arbitrary<String> versions() {
    Arbitrary<String> number =
        Arbitraries.frequencyOf(
            Tuple.of(8, Arbitraries.integers().between(0, 12).map(String::valueOf)),
            Tuple.of(1, Arbitraries.of("00", "010", "20250101")),
            Tuple.of(1, Arbitraries.just("123456789012345678901")));
    Arbitrary<String> word =
        Arbitraries.of(
            "alpha",
            "beta",
            "milestone",
            "rc",
            "cr",
            "snapshot",
            "ga",
            "final",
            "release",
            "sp",
            "a",
            "b",
            "m",
            "foo",
            "jre",
            "jre8",
            "jre11",
            "android",
            "v",
            "preview");
    Arbitrary<String> part =
        Arbitraries.frequencyOf(
            Tuple.of(6, number),
            Tuple.of(3, word),
            Tuple.of(2, Combinators.combine(word, number).as(String::concat)),
            Tuple.of(1, Combinators.combine(number, word).as(String::concat)),
            Tuple.of(1, Arbitraries.just("")));
    return Combinators.combine(
            part.list().ofMinSize(1).ofMaxSize(6),
            separators().list().ofSize(6),
            Arbitraries.of(true, false))
        .as((parts, separators, upper) -> {
          StringBuilder version = new StringBuilder(parts.get(0));
          for (int i = 1; i < parts.size(); i++) {
            version.append(separators.get(i)).append(parts.get(i));
          }
          return upper ? version.toString().toUpperCase(Locale.ROOT) : version.toString();
        });
  }

  /** Two spellings of one version. */
  @Provide
  Arbitrary<List<String>> respellings() {
    Arbitrary<String> suffix =
        Arbitraries.of("", "-alpha-1", "-beta2", "-rc1", "-SNAPSHOT", "-sp1", "-foo");
    return Combinators.combine(releases(), suffix, Arbitraries.integers().between(0, 5))
        .as((release, qualifier, how) -> {
          String version = release + qualifier;
          String other =
              switch (how) {
                case 0 -> version.toUpperCase(Locale.ROOT);
                case 1 -> release + ".0" + qualifier;
                case 2 -> qualifier.isEmpty() ? release + "-0" : version;
                case 3 -> version.replace("-rc", "-cr");
                case 4 -> qualifier.isEmpty() ? release + ".Final" : version;
                default -> version.replace("-alpha-", "-a").replace("-beta", "-b");
              };
          return List.of(version, other);
        });
  }

  @Provide
  Arbitrary<String> releases() {
    return Arbitraries.integers()
        .between(0, 20)
        .list()
        .ofMinSize(1)
        .ofMaxSize(4)
        .map(numbers -> String.join(".", numbers.stream().map(String::valueOf).toList()));
  }

  @Provide
  Arbitrary<String> preReleases() {
    return Arbitraries.of(
        "alpha",
        "alpha1",
        "a1",
        "beta",
        "beta-2",
        "b3",
        "milestone1",
        "m2",
        "rc",
        "RC1",
        "cr2",
        "SNAPSHOT");
  }

  @Provide
  Arbitrary<String> separators() {
    return Arbitraries.of(".", "-", "_");
  }

  @Provide
  Arbitrary<String> text() {
    return Arbitraries.oneOf(
        Arbitraries.strings().ofMaxLength(20),
        Arbitraries.strings().withChars("0123456789.-_abrcvjeSP١१１").ofMaxLength(20));
  }
}
