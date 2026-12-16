package dev.balakmran.sterling;

import static dev.balakmran.sterling.CveMatching.ORDER;
import static dev.balakmran.sterling.CveMatching.TRIES;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.CveMatching.Database;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import org.jspecify.annotations.Nullable;

/**
 * What fix-cves suggests for a vulnerable module, whatever its releases, advisories and the
 * repositories' refusals: lowestClean is the lowest clean release they serve, newestCleanPatch the
 * newest clean one they serve in its minor, and leastVulnerable, only when neither exists, the
 * served release with fewest advisories.
 */
class CveChoicePropertyTest {
  private static final String MODULE = "com.example:lib";

  /** A module's situation: its version, the releases listed, the advisories and what is served. */
  record Situation(
      String version,
      List<String> releases,
      List<Map<String, Object>> advisories,
      Set<String> served) {}

  @Property(tries = 1000)
  void theSuggestionIsCleanServedAndNoHigherThanNeeded(@ForAll("situations") Situation situation) {
    Database db = CveMatching.database(situation.advisories());
    String version = situation.version();
    List<String> asked = new ArrayList<>();
    Predicate<String> served =
        release -> asked.add(release) && situation.served().contains(release);

    Map<String, @Nullable Object> choice =
        CveMatching.choose(db, MODULE, version, situation.releases(), served);

    // The same answer twice, and never more than a bounded number of questions to the repositories.
    assertThat(
            CveMatching.choose(
                db, MODULE, version, situation.releases(), r -> situation.served().contains(r)))
        .isEqualTo(choice);
    assertThat(asked).hasSizeLessThanOrEqualTo(2 * TRIES);

    String lowest = (String) choice.get("lowestClean");
    String newest = (String) choice.get("newestCleanPatch");
    @SuppressWarnings("unchecked")
    Map<String, Object> least = (Map<String, Object>) choice.get("leastVulnerable");
    List<String> later = later(situation);
    List<String> clean = later.stream().filter(r -> db.isClean(MODULE, r)).toList();
    boolean listed = !situation.releases().isEmpty();

    if (lowest == null) {
      assertThat(newest).isNull();
      if (listed && clean.size() <= TRIES) {
        assertThat(clean).noneMatch(situation.served()::contains);
      }
    } else {
      assertThat(least).isNull();
      assertCandidate(situation, lowest);
      assertThat(db.isClean(MODULE, lowest)).isTrue();
      // Lowest: every clean release below it was refused.
      assertThat(clean)
          .filteredOn(r -> ORDER.compare(r, lowest) < 0)
          .noneMatch(situation.served()::contains);

      assertThat(newest).isNotNull();
      assertCandidate(situation, newest);
      assertThat(db.isClean(MODULE, newest)).isTrue();
      assertThat(ORDER.compare(newest, lowest)).isNotNegative();
      assertThat(CveMatching.same(newest, lowest, 2)).isTrue();
      List<String> patches =
          clean.stream()
              .filter(r -> CveMatching.same(r, lowest, 2) && ORDER.compare(r, lowest) > 0)
              .toList();
      if (listed && patches.size() <= TRIES) {
        assertThat(patches)
            .filteredOn(r -> ORDER.compare(r, newest) > 0)
            .noneMatch(situation.served()::contains);
      }
    }

    int count = db.ids(MODULE, version).size();
    List<String> fewer =
        later.stream().filter(r -> db.suspected(MODULE, r).size() < count).toList();
    if (least != null) {
      String release = (String) Objects.requireNonNull(least.get("version"));
      assertCandidate(situation, release);
      assertThat(least.get("advisories")).isEqualTo(db.suspected(MODULE, release));
      assertThat(db.suspected(MODULE, release)).hasSizeLessThan(count);
      if (listed && fewer.size() <= TRIES) {
        int size = db.suspected(MODULE, release).size();
        // Fewest advisories, and the lowest of those.
        assertThat(fewer)
            .filteredOn(situation.served()::contains)
            .allMatch(r ->
                db.suspected(MODULE, r).size() > size
                    || (db.suspected(MODULE, r).size() == size && ORDER.compare(r, release) >= 0));
      }
    } else if (lowest == null && listed && fewer.size() <= TRIES) {
      assertThat(fewer).noneMatch(situation.served()::contains);
    }
  }

  // A suggestion is a later release a project on this version could take, which the repositories
  // serve.
  private static void assertCandidate(Situation situation, String release) {
    assertThat(ORDER.compare(release, situation.version())).isPositive();
    assertThat(CveMatching.suits(situation.version(), release)).isTrue();
    assertThat(situation.served()).contains(release);
    if (situation.releases().isEmpty()) {
      assertThat(fixed(situation)).contains(release);
    } else {
      assertThat(situation.releases()).contains(release);
    }
  }

  // The releases listed after this version that it suits: what a suggestion is chosen from.
  private static List<String> later(Situation situation) {
    return situation.releases().stream()
        .filter(r -> ORDER.compare(r, situation.version()) > 0)
        .filter(r -> CveMatching.suits(situation.version(), r))
        .toList();
  }

  // Every version an advisory names as fixed.
  @SuppressWarnings("unchecked")
  private static List<String> fixed(Situation situation) {
    List<String> fixed = new ArrayList<>();
    for (Map<String, Object> advisory : situation.advisories()) {
      for (Map<String, Object> affected :
          (List<Map<String, Object>>) Objects.requireNonNull(advisory.get("affected"))) {
        for (Map<String, Object> range :
            (List<Map<String, Object>>) Objects.requireNonNull(affected.get("ranges"))) {
          for (Map<String, String> event :
              (List<Map<String, String>>) Objects.requireNonNull(range.get("events"))) {
            if (event.containsKey("fixed")) {
              fixed.add(event.get("fixed"));
            }
          }
        }
      }
    }
    return fixed;
  }

  @Provide
  Arbitrary<Situation> situations() {
    return Arbitraries.of(List.of(""), List.of(".jre8", ".jre11"))
        .map(CveChoicePropertyTest::universe)
        .flatMap(universe -> {
          Arbitrary<String> any = Arbitraries.of(universe);
          Arbitrary<List<String>> releases =
              Arbitraries.frequencyOf(
                  Tuple.of(1, Arbitraries.just(List.<String>of())),
                  Tuple.of(
                      6, any.set().ofMaxSize(universe.size()).map(CveChoicePropertyTest::sorted)));
          Arbitrary<Map<String, Object>> advisory =
              Combinators.combine(
                      Arbitraries.frequencyOf(Tuple.of(1, Arbitraries.just("0")), Tuple.of(4, any)),
                      Arbitraries.of("fixed", "last_affected", ""),
                      any,
                      any.list().ofMaxSize(2),
                      Arbitraries.of(MODULE, MODULE, MODULE, "com.example:other"))
                  .as(CveChoicePropertyTest::advisory);
          Arbitrary<List<Map<String, Object>>> advisories =
              advisory.list().ofMaxSize(5).map(CveChoicePropertyTest::numbered);
          return Combinators.combine(
                  any, releases, advisories, any.set().ofMaxSize(universe.size()))
              .as(Situation::new);
        });
  }

  // Up to 36 releases in each variant: majors 0 to 2, minors 0 to 2, patches 0 to 3.
  private static List<String> universe(List<String> variants) {
    List<String> universe = new ArrayList<>();
    for (int major = 0; major < 3; major++) {
      for (int minor = 0; minor < 3; minor++) {
        for (int patch = 0; patch < 4; patch++) {
          for (String variant : variants) {
            universe.add(major + "." + minor + "." + patch + variant);
          }
        }
      }
    }
    return universe;
  }

  private static List<String> sorted(Set<String> releases) {
    List<String> sorted = new ArrayList<>(releases);
    sorted.sort(ORDER);
    return sorted;
  }

  private static Map<String, Object> advisory(
      String introduced, String end, String at, List<String> versions, String module) {
    List<Map<String, String>> events = new ArrayList<>();
    events.add(Map.of("introduced", introduced));
    if (!end.isEmpty()) {
      events.add(Map.of(end, at));
    }
    Map<String, Object> affected = new LinkedHashMap<>();
    affected.put("package", Map.of("ecosystem", "Maven", "name", module));
    affected.put("ranges", List.of(Map.of("type", "ECOSYSTEM", "events", events)));
    affected.put("versions", versions);
    Map<String, Object> advisory = new LinkedHashMap<>();
    advisory.put("modified", "2026-01-01T00:00:00Z");
    advisory.put("affected", List.of(affected));
    return advisory;
  }

  private static List<Map<String, Object>> numbered(List<Map<String, Object>> advisories) {
    List<Map<String, Object>> numbered = new ArrayList<>();
    for (int i = 0; i < advisories.size(); i++) {
      Map<String, Object> advisory = new LinkedHashMap<>(advisories.get(i));
      advisory.put("id", "GHSA-" + i);
      numbered.add(advisory);
    }
    return numbered;
  }
}
