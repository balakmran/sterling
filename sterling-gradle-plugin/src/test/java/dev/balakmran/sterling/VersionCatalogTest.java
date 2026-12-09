package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Checks the grouping, sorting and naming rules in the header of the version catalog. */
class VersionCatalogTest {
  private static final List<String> TABLES = List.of("[versions]", "[libraries]", "[plugins]");
  private static final Pattern GROUP_HEADER =
      Pattern.compile("^# --- (Consumer tools|Sterling build)\\b.*");
  private static final Pattern ENTRY = Pattern.compile("^([a-z0-9-]+)\\s*=\\s*(.+)$");
  private static final Pattern VERSION_REF =
      Pattern.compile("version\\.ref\\s*=\\s*\"([a-z0-9-]+)\"");
  private static final Pattern INLINE_VERSION = Pattern.compile("\\bversion\\s*=\\s*\"");

  @Test
  void eachTableHasBothGroupsInOrderWithSortedKeys() throws IOException {
    Map<String, List<String>> tableGroups = new LinkedHashMap<>();
    Map<String, List<String>> groupKeys = new LinkedHashMap<>();
    String table = null;
    String group = null;
    for (String raw : catalogLines()) {
      String line = raw.trim();
      if (line.isEmpty()) {
        continue;
      }
      if (line.startsWith("[")) {
        table = line;
        group = null;
        tableGroups.put(table, new ArrayList<>());
        continue;
      }
      if (table == null) {
        continue;
      }
      Matcher header = GROUP_HEADER.matcher(line);
      if (header.matches()) {
        group = header.group(1);
        Objects.requireNonNull(tableGroups.get(table)).add(group);
        groupKeys.put(table + " " + group, new ArrayList<>());
        continue;
      }
      if (line.startsWith("#")) {
        continue;
      }
      Matcher entry = ENTRY.matcher(line);
      assertThat(entry.matches()).describedAs("Unexpected line in %s: %s", table, line).isTrue();
      assertThat(group).describedAs("Entry outside a group in %s: %s", table, line).isNotNull();
      Objects.requireNonNull(groupKeys.get(table + " " + group)).add(entry.group(1));
    }

    assertThat(tableGroups.keySet()).containsExactlyElementsOf(TABLES);
    for (String t : TABLES) {
      assertThat(tableGroups.get(t))
          .describedAs("%s groups", t)
          .containsExactly("Consumer tools", "Sterling build");
    }
    groupKeys.forEach(
        (name, keys) -> assertThat(keys).describedAs("%s keys", name).isNotEmpty().isSorted());
  }

  @Test
  void everyAliasUsesVersionRefAndStartsWithItsVersionKey() throws IOException {
    Set<String> versionKeys = new LinkedHashSet<>();
    String table = null;
    for (String raw : catalogLines()) {
      String line = raw.trim();
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      if (line.startsWith("[")) {
        table = line;
        continue;
      }
      Matcher entry = ENTRY.matcher(line);
      if (!entry.matches()) {
        continue;
      }
      String key = entry.group(1);
      String value = entry.group(2);
      if ("[versions]".equals(table)) {
        versionKeys.add(key);
        continue;
      }
      assertThat(INLINE_VERSION.matcher(value).find())
          .describedAs("Inline version in %s %s", table, key)
          .isFalse();
      Matcher ref = VERSION_REF.matcher(value);
      assertThat(ref.find()).describedAs("No version.ref in %s %s", table, key).isTrue();
      String versionKey = ref.group(1);
      assertThat(versionKeys)
          .describedAs("Unknown version.ref in %s %s", table, key)
          .contains(versionKey);
      assertThat(key)
          .describedAs("%s %s is named after its version, %s", table, key, versionKey)
          .startsWith(versionKey);
    }
  }

  private static List<String> catalogLines() throws IOException {
    return Files.readAllLines(Path.of(System.getProperty("sterling.catalog")));
  }
}
