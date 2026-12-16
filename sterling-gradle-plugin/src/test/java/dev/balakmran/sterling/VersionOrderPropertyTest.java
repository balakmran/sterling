package dev.balakmran.sterling;

import static dev.balakmran.sterling.CveMatching.ORDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

/**
 * fix-cves' version order is a total order, as sorting releases and matching the advisories' ranges
 * need, and puts pre-releases before their release.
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
