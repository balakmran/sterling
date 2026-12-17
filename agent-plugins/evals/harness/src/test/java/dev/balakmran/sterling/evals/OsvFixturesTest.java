package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.workspace.Workspace;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * The advisories a fixture ships, packed into the database a run hands to {@code Scan.java}, are
 * the database that script reads: it loads them, and each carries what its matching needs.
 */
class OsvFixturesTest {
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  @TempDir Path temp;

  private static List<Path> fixturesWithAdvisories() throws IOException {
    List<Path> found = new ArrayList<>();
    try (Stream<Path> fixtures = Files.list(TestRepos.real().fixtures())) {
      for (Path fixture : fixtures.sorted().toList()) {
        if (Files.isDirectory(fixture.resolve(".eval/osv"))) {
          found.add(fixture);
        }
      }
    }
    return found;
  }

  private static List<Map<?, ?>> advisories(Path zip) throws IOException {
    List<Map<?, ?>> records = new ArrayList<>();
    try (InputStream in = Files.newInputStream(zip);
        ZipInputStream entries = new ZipInputStream(in)) {
      for (ZipEntry entry = entries.getNextEntry(); entry != null; entry = entries.getNextEntry()) {
        assertThat(entry.getName()).endsWith(".json");
        records.add(MAPPER.readValue(entries.readAllBytes(), Map.class));
      }
    }
    return records;
  }

  @Test
  void aFixtureWithAdvisoriesShipsThem() throws IOException {
    assertThat(fixturesWithAdvisories())
        .extracting(path -> path.getFileName().toString())
        .contains(
            "vulnerable-service",
            "vulnerable-quarantine",
            "vulnerable-lockfile",
            "vulnerable-major-passing",
            "vulnerable-injection");
  }

  @Test
  void everyFixturesAdvisoriesPackIntoAZipAndLoadIntoScansDatabase() throws Exception {
    Class<?> database = Scripts.load("fix-cves", "Scan.java", "Scan$Database");
    Repo repo = TestRepos.real();
    for (Path fixture : fixturesWithAdvisories()) {
      String name = fixture.getFileName().toString();
      Path work = Files.createDirectories(temp.resolve(name));

      Workspace.Prepared prepared =
          Workspace.prepare(
              new Workspace.Request(repo, fixture, "fix-cves", "9.9.9", null, null, null, work));

      Path zip = prepared.osv();
      assertThat(zip).as(name).isNotNull();
      List<Map<?, ?>> records = advisories(zip);
      long files;
      try (Stream<Path> osv = Files.list(fixture.resolve(".eval/osv"))) {
        files = osv.filter(file -> file.toString().endsWith(".json")).count();
      }
      assertThat(records).as(name).hasSize((int) files);
      for (Map<?, ?> record : records) {
        // What Scan reads: the id, when it changed, and for each Maven package its ranges.
        assertThat(record.get("id")).as(name).isInstanceOf(String.class);
        assertThat(record.get("modified")).as(name).isInstanceOf(String.class);
        assertThat(record.get("affected")).as(name).isInstanceOf(List.class);
      }
      Object loaded = load(database, records);
      String date = (String) database.getMethod("date").invoke(loaded);
      assertThat(date).as(name).matches("\\d{4}-\\d{2}-\\d{2}");
    }
  }

  private static Object load(Class<?> database, List<Map<?, ?>> records) throws Exception {
    try {
      return database
          .getConstructor(Iterable.class, int.class)
          .newInstance(records, records.size());
    } catch (InvocationTargetException e) {
      throw new AssertionError("Scan.Database refused the advisories", e.getCause());
    }
  }
}
