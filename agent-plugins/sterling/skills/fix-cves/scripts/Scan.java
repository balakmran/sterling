import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Checks what the build resolves for known vulnerabilities and writes
 * build/sterling-agent/cves.json. It changes nothing else.
 *
 * <p>OSV's Maven database is downloaded to build/sterling-agent/ and matched there: nothing about
 * the project is sent anywhere. STERLING_OSV_DATABASE names a local copy to use instead, or a
 * mirror's URL.
 *
 * <p>Exits 1, leaving no cves.json, when the database can't be read, a dependency isn't resolved or
 * no project applies the java plugin: then nothing is known, which is not the same as no
 * vulnerabilities.
 *
 * <p>The init script resolves the build and asks the repositories; the matching is here, in {@link
 * Versions}, {@link Database} and {@link #choose}. This file compiles itself to
 * build/sterling-agent/scan-classes/ for the init script to load, so the tests check the code the
 * scan runs.
 *
 * <p>Usage, from the project root: {@code java <skill>/scripts/Scan.java}
 *
 * <p>Java 17 language only, so a JDK below 21 still runs it.
 */
public final class Scan {
  /** How many releases to try for one suggestion, so a repository that refuses them all can't stall the scan. */
  public static final int TRIES = 10;

  private Scan() {}

  public static void main(String[] args) throws Exception {
    if (args.length != 0) {
      System.err.println("usage: Scan.java (no arguments)");
      System.exit(2);
    }
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    Path wrapper = Path.of(windows ? "gradlew.bat" : "gradlew").toAbsolutePath();
    if (!Files.isRegularFile(wrapper)) {
      System.err.println("Scan.java: no ./gradlew here; run from the project root.");
      System.exit(2);
    }
    if (!windows && !Files.isExecutable(wrapper)) {
      System.err.println("Scan.java: ./gradlew isn't executable; run chmod +x gradlew.");
      System.exit(2);
    }
    String self = System.getProperty("jdk.launcher.sourcefile");
    if (self == null) {
      throw new IllegalStateException("run this file with java <path>/Scan.java");
    }
    Path source = Path.of(self).toAbsolutePath();
    Path initScript = source.resolveSibling("scan.init.gradle.kts");
    Path directory = Path.of("build", "sterling-agent");
    Path classes = compile(source, directory.resolve("scan-classes")).toAbsolutePath();

    Files.deleteIfExists(directory.resolve("cves.json"));
    // Every project must be configured, to be scanned. Isolated Projects, whose property has had
    // two names, needs the configuration cache, so both go. Candidate release probes resolve
    // versions not yet in gradle/verification-metadata.xml, and the scan runs no dependency code.
    Process gradle =
        new ProcessBuilder(
                List.of(
                    wrapper.toString(),
                    "-q",
                    "--no-configure-on-demand",
                    "--no-configuration-cache",
                    "--dependency-verification=off",
                    "-Dorg.gradle.unsafe.isolated-projects=false",
                    "-Dorg.gradle.isolated-projects=false",
                    "-Psterling.scanClasses=" + classes,
                    "--init-script",
                    initScript.toString(),
                    "sterlingCveScan"))
            .inheritIO()
            .start();
    if (gradle.waitFor() != 0) {
      System.err.println(
          "Scan.java: the scan failed, so nothing is known about this build's vulnerabilities.");
      System.exit(1);
    }
    System.out.println("cves: build/sterling-agent/cves.json");
  }

  /**
   * Compiles this file for the init script, unless the directory already has this version of it.
   * Java 17 bytecode, since Gradle's JVM can be older than the one running this.
   */
  static Path compile(Path source, Path classes) throws IOException {
    byte[] text = Files.readAllBytes(source);
    Path stamp = classes.resolve("source.sha256");
    String hash = sha256(text);
    if (Files.isRegularFile(stamp) && Files.readString(stamp).equals(hash)) {
      return classes;
    }
    if (Files.isDirectory(classes)) {
      try (Stream<Path> files = Files.walk(classes)) {
        for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
          Files.delete(file);
        }
      }
    }
    Files.createDirectories(classes);
    JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
    if (javac == null) {
      throw new IllegalStateException("Scan.java needs a JDK, not a JRE: javac isn't there.");
    }
    int code =
        javac.run(
            null,
            null,
            null,
            "--release",
            "17",
            "-proc:none",
            "-nowarn",
            "-d",
            classes.toString(),
            source.toString());
    if (code != 0) {
      throw new IllegalStateException("Scan.java couldn't compile itself to " + classes);
    }
    Files.writeString(stamp, hash);
    return classes;
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Orders versions as Maven's version order specification does. */
  public static final class Versions implements Comparator<String> {
    /** The order. */
    public static final Versions ORDER = new Versions();

    private static final List<String> QUALIFIERS =
        List.of("alpha", "beta", "milestone", "rc", "snapshot", "", "sp");
    private static final Map<String, String> ALIASES =
        Map.of("ga", "", "final", "", "release", "", "cr", "rc");
    private static final Map<String, String> SHORT = Map.of("a", "alpha", "b", "beta", "m", "milestone");
    private static final Pattern RUN = Pattern.compile("[0-9]+|[^0-9]+");
    private static final Pattern VARIANT = Pattern.compile("[.-]?((?:jre|jdk|java|android)[0-9]*)");
    private static final Pattern WORD = Pattern.compile("[a-z]+");
    private static final Map<String, List<Token>> PARSED = new java.util.concurrent.ConcurrentHashMap<>();

    private Versions() {}

    /** A number or a qualifier, with the separator before it. */
    private record Token(boolean hyphen, String text, BigInteger number) {
      boolean isNumber() {
        return number != null;
      }

      boolean isNull() {
        return number != null ? number.signum() == 0 : text.isEmpty();
      }
    }

    private static List<Token> tokens(String version) {
      return PARSED.computeIfAbsent(version, Versions::parse);
    }

    private static List<Token> parse(String version) {
      List<Token> all = new ArrayList<>();
      boolean hyphen = true;
      boolean pending = true;
      String lower = version.toLowerCase(Locale.ROOT);
      int start = 0;
      for (int i = 0; i <= lower.length(); i++) {
        char c = i < lower.length() ? lower.charAt(i) : '.';
        boolean separator = c == '.' || c == '-' || c == '_';
        if (!separator) {
          continue;
        }
        String piece = lower.substring(start, i);
        start = i + 1;
        if (!piece.isEmpty()) {
          List<String> runs = new ArrayList<>();
          Matcher run = RUN.matcher(piece);
          while (run.find()) {
            runs.add(run.group());
          }
          for (int r = 0; r < runs.size(); r++) {
            if (r > 0) {
              hyphen = true;
            }
            String text = runs.get(r);
            if (isAsciiDigit(text.charAt(0))) {
              all.add(new Token(hyphen, "", new BigInteger(text)));
            } else {
              String word = r + 1 < runs.size() ? SHORT.getOrDefault(text, text) : text;
              all.add(new Token(hyphen, ALIASES.getOrDefault(word, word), null));
            }
          }
          pending = false;
        }
        if (i == lower.length()) {
          break;
        }
        // An empty token counts as 0.
        if (pending) {
          all.add(new Token(hyphen, "", BigInteger.ZERO));
        }
        hyphen = c != '.';
        pending = true;
      }
      // Nulls go at the end, and before a hyphen or a qualifier: "1.0.0.RC1" is "1-RC1".
      for (int i = all.size() - 1; i > 0; i--) {
        if (!all.get(i).isNull()) {
          continue;
        }
        Token next = i + 1 < all.size() ? all.get(i + 1) : null;
        if (next == null || (!all.get(i).hyphen() && (next.hyphen() || !next.isNumber()))) {
          all.remove(i);
        }
      }
      return all;
    }

    private static int rank(String word) {
      int rank = QUALIFIERS.indexOf(word);
      return rank < 0 ? QUALIFIERS.size() : rank;
    }

    // ".qualifier" = "-qualifier" < "-number" < ".number"
    private static int kind(Token token) {
      return !token.isNumber() ? 0 : token.hyphen() ? 1 : 2;
    }

    private static int compare(Token a, Token b) {
      if (kind(a) != kind(b)) {
        return Integer.compare(kind(a), kind(b));
      }
      if (a.isNumber() && b.isNumber()) {
        return a.number().compareTo(b.number());
      }
      int byRank = Integer.compare(rank(a.text()), rank(b.text()));
      if (byRank != 0) {
        return byRank;
      }
      // Unknown qualifiers, which rank alike, go in text order.
      return rank(a.text()) == QUALIFIERS.size() ? a.text().compareTo(b.text()) : 0;
    }

    /** What a missing token counts as, beside this one. */
    private static Token padding(Token other) {
      return other.isNumber() && !other.hyphen()
          ? new Token(false, "", BigInteger.ZERO)
          : new Token(other.hyphen(), "", null);
    }

    @Override
    public int compare(String a, String b) {
      List<Token> x = tokens(a);
      List<Token> y = tokens(b);
      for (int i = 0; i < Math.max(x.size(), y.size()); i++) {
        Token left = i < x.size() ? x.get(i) : padding(y.get(i));
        Token right = i < y.size() ? y.get(i) : padding(x.get(i));
        int order = compare(left, right);
        if (order != 0) {
          return order;
        }
      }
      return 0;
    }

    /** Whether a version is a pre-release: alpha, beta, milestone, release candidate or snapshot. */
    public static boolean isEarly(String version) {
      return tokens(version).stream()
          .anyMatch(token -> !token.isNumber() && rank(token.text()) < QUALIFIERS.indexOf(""));
    }

    private static Set<String> variants(String version) {
      Set<String> found = new HashSet<>();
      Matcher matcher = VARIANT.matcher(version.toLowerCase(Locale.ROOT));
      while (matcher.find()) {
        found.add(matcher.group(1));
      }
      return found;
    }

    /** This version without the Java variant it's built for, so "12.8.2.jre8" is "12.8.2". */
    public static String plain(String version) {
      return VARIANT.matcher(version.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    /**
     * Whether a project on one version could take the other: the same Java variant, such as "jre"
     * or "jre8", no new word such as "preview", and not a date where the project has a number.
     */
    public static boolean suits(String from, String to) {
      return variants(from).equals(variants(to))
          && words(from).containsAll(words(to))
          && (isDate(from) || !isDate(to));
    }

    private static Set<String> words(String version) {
      Set<String> words = new HashSet<>();
      Matcher matcher = WORD.matcher(version.toLowerCase(Locale.ROOT));
      while (matcher.find()) {
        String word = matcher.group();
        if (!word.equals("v") && !ALIASES.containsKey(word) && !QUALIFIERS.contains(word)) {
          words.add(word);
        }
      }
      return words;
    }

    // Only ASCII digits are numbers: another script's digit is a letter here, as in parse.
    private static boolean isAsciiDigit(char c) {
      return c >= '0' && c <= '9';
    }

    private static boolean isDate(String version) {
      int digits = 0;
      while (digits < version.length() && isAsciiDigit(version.charAt(digits))) {
        digits++;
      }
      return digits >= 6;
    }

    /** How far apart two versions are: "major", "minor" or "patch". */
    public static String jump(String from, String to) {
      return !same(from, to, 1) ? "major" : !same(from, to, 2) ? "minor" : "patch";
    }

    /** Whether the first numbers, such as major and minor, are the same. */
    public static boolean same(String a, String b, int count) {
      for (int i = 0; i < count; i++) {
        if (number(a, i) != number(b, i)) {
          return false;
        }
      }
      return true;
    }

    private static int number(String version, int index) {
      String lower = version.toLowerCase(Locale.ROOT);
      String[] parts = (lower.startsWith("v") ? lower.substring(1) : lower).split("[.-]", -1);
      if (index >= parts.length) {
        return 0;
      }
      try {
        return Integer.parseInt(parts[index]);
      } catch (NumberFormatException e) {
        return 0;
      }
    }
  }

  /** OSV's Maven advisories, matched here so nothing about the project is sent anywhere. */
  public static final class Database {
    private record Affected(String id, Set<String> versions, List<List<String[]>> ranges) {}

    private final Map<String, List<Affected>> byPackage = new HashMap<>();
    private final Map<String, Map<String, Object>> records = new HashMap<>();
    /** Every id and alias in the file, withdrawn ones included. */
    private final Set<String> known = new HashSet<>();

    private final String date;

    /**
     * Reads the advisories, as OSV's JSON parsed to maps and lists.
     *
     * @param all every record in the database
     * @param smallest how many advisories make a whole database: fewer is a truncated download
     * @throws IOException when there are fewer than that
     */
    public Database(Iterable<? extends Map<?, ?>> all, int smallest) throws IOException {
      for (Map<?, ?> record : all) {
        String id = (String) record.get("id");
        known.add(id);
        for (Object alias : list(record.get("aliases"))) {
          known.add((String) alias);
        }
        if (record.get("withdrawn") != null) {
          continue;
        }
        List<Map<String, Object>> kept = new ArrayList<>();
        for (Object item : list(record.get("affected"))) {
          Map<?, ?> affected = (Map<?, ?>) item;
          Map<?, ?> pkg = (Map<?, ?>) affected.get("package");
          if (pkg == null || !"Maven".equals(pkg.get("ecosystem"))) {
            continue;
          }
          Map<String, Object> lean = new LinkedHashMap<>();
          lean.put("package", pkg);
          lean.put("ranges", affected.get("ranges"));
          kept.add(lean);
          List<List<String[]>> ranges = new ArrayList<>();
          for (Map<?, ?> range : ranges(affected)) {
            List<String[]> events = new ArrayList<>();
            for (Object event : list(range.get("events"))) {
              for (Map.Entry<?, ?> entry : ((Map<?, ?>) event).entrySet()) {
                events.add(new String[] {(String) entry.getKey(), (String) entry.getValue()});
              }
            }
            ranges.add(events);
          }
          Set<String> versions = new HashSet<>();
          for (Object version : list(affected.get("versions"))) {
            versions.add((String) version);
          }
          byPackage
              .computeIfAbsent((String) pkg.get("name"), name -> new ArrayList<>())
              .add(new Affected(id, versions, ranges));
        }
        // Only what the scan reads: details, references and the lists of versions are the bulk.
        Map<String, Object> lean = new LinkedHashMap<>();
        for (String key : List.of("id", "aliases", "summary", "modified", "database_specific")) {
          lean.put(key, record.get(key));
        }
        lean.put("affected", kept);
        records.put(id, lean);
      }
      // An empty or truncated download must never read as "no vulnerabilities".
      if (records.size() < smallest) {
        throw new IOException("only " + records.size() + " advisories");
      }
      date =
          records.values().stream()
              .map(record -> (String) record.get("modified"))
              .max(Comparator.naturalOrder())
              .map(modified -> modified.substring(0, Math.min(10, modified.length())))
              .orElse("");
    }

    /** When the newest advisory in the file changed, as yyyy-mm-dd. */
    public String date() {
      return date;
    }

    // In version order, "0" first, with "introduced" before "fixed" at the same version.
    private static final Comparator<String[]> ORDER =
        Comparator.<String[], Boolean>comparing(event -> !event[1].equals("0"))
            .thenComparing(event -> event[1], Versions.ORDER)
            .thenComparing(event -> !event[0].equals("introduced"));

    private static boolean inRange(String version, List<String[]> events) {
      List<String[]> sorted = new ArrayList<>(events);
      sorted.sort(ORDER);
      boolean affected = false;
      for (String[] event : sorted) {
        String at = event[1];
        switch (event[0]) {
          case "introduced" -> {
            if (at.equals("0") || Versions.ORDER.compare(version, at) >= 0) {
              affected = true;
            }
          }
          case "fixed" -> {
            if (Versions.ORDER.compare(version, at) >= 0) {
              affected = false;
            }
          }
          case "last_affected" -> {
            if (Versions.ORDER.compare(version, at) > 0) {
              affected = false;
            }
          }
          default -> {}
        }
      }
      return affected;
    }

    /** The advisories that affect a version of a module, sorted. */
    public Set<String> ids(String name, String version) {
      Set<String> ids = new TreeSet<>();
      for (Affected affected : byPackage.getOrDefault(name, List.of())) {
        boolean listed =
            affected.versions().stream()
                .anyMatch(v -> v.equals(version) || Versions.ORDER.compare(v, version) == 0);
        if (listed || affected.ranges().stream().anyMatch(range -> inRange(version, range))) {
          ids.add(affected.id());
        }
      }
      return ids;
    }

    /**
     * The advisories that may affect a version that could be suggested. An advisory often names one
     * variant only, so its ranges are also tried without it: "jre8" sorts before "jre11".
     */
    public Set<String> suspected(String name, String version) {
      String plain = Versions.plain(version);
      Set<String> suspected = new LinkedHashSet<>(ids(name, version));
      Set<String> unvaried = new TreeSet<>();
      for (Affected affected : byPackage.getOrDefault(name, List.of())) {
        for (List<String[]> range : affected.ranges()) {
          List<String[]> plainRange = new ArrayList<>();
          for (String[] event : range) {
            plainRange.add(new String[] {event[0], Versions.plain(event[1])});
          }
          if (inRange(plain, plainRange)) {
            unvaried.add(affected.id());
            break;
          }
        }
      }
      suspected.addAll(unvaried);
      return suspected;
    }

    /** Whether nothing is known about a version that could be suggested. */
    public boolean isClean(String name, String version) {
      return suspected(name, version).isEmpty();
    }

    /** An advisory, as OSV's JSON. */
    public Map<String, Object> advisory(String id) {
      Map<String, Object> record = records.get(id);
      if (record == null) {
        throw new IllegalArgumentException("no advisory " + id);
      }
      return record;
    }

    /** Whether the file has this advisory, by its id or an alias such as a CVE id. */
    public boolean knows(String id) {
      return known.contains(id);
    }
  }

  /** The ranges of an affected package's versions: a "GIT" range names commits instead. */
  static List<Map<?, ?>> ranges(Map<?, ?> affected) {
    List<Map<?, ?>> ranges = new ArrayList<>();
    for (Object range : list(affected.get("ranges"))) {
      if (!"GIT".equals(((Map<?, ?>) range).get("type"))) {
        ranges.add((Map<?, ?>) range);
      }
    }
    return ranges;
  }

  /** The versions an advisory names as fixed, for each Maven package it affects. */
  public static Map<String, List<String>> fixes(Map<?, ?> advisory) {
    Map<String, List<String>> fixes = new LinkedHashMap<>();
    for (Object item : list(advisory.get("affected"))) {
      Map<?, ?> affected = (Map<?, ?>) item;
      Map<?, ?> pkg = (Map<?, ?>) affected.get("package");
      if (pkg == null || !"Maven".equals(pkg.get("ecosystem"))) {
        continue;
      }
      List<String> fixed = fixes.computeIfAbsent((String) pkg.get("name"), name -> new ArrayList<>());
      for (Map<?, ?> range : ranges(affected)) {
        for (Object event : list(range.get("events"))) {
          Object version = ((Map<?, ?>) event).get("fixed");
          if (version != null && !fixed.contains(version)) {
            fixed.add((String) version);
          }
        }
      }
    }
    return fixes;
  }

  /**
   * The later versions a project on this one could take, lowest first: the releases the
   * repositories list, or, when they list none, what the advisories name as fixed.
   */
  static List<String> later(Database db, String name, String version, List<String> releases) {
    List<String> later = new ArrayList<>();
    if (releases.isEmpty()) {
      for (String fixed : fixedVersions(db, name, version)) {
        if (Versions.suits(version, fixed)) {
          later.add(fixed);
        }
      }
      return later;
    }
    for (String release : releases) {
      if (Versions.ORDER.compare(release, version) > 0 && Versions.suits(version, release)) {
        later.add(release);
      }
    }
    return later;
  }

  /** What the advisories name as fixed, for a repository that doesn't list its versions. */
  static List<String> fixedVersions(Database db, String name, String version) {
    Set<String> found = new LinkedHashSet<>();
    Deque<String> versions = new ArrayDeque<>(List.of(version));
    // A fixed version can have an advisory of its own, whose fix is then a candidate too.
    while (!versions.isEmpty()) {
      for (String id : db.ids(name, versions.removeFirst())) {
        for (String fixed : fixes(db.advisory(id)).getOrDefault(name, List.of())) {
          if (Versions.ORDER.compare(fixed, version) > 0
              && !Versions.isEarly(fixed)
              && found.add(fixed)) {
            versions.add(fixed);
          }
        }
      }
    }
    List<String> sorted = new ArrayList<>(found);
    sorted.sort(Versions.ORDER);
    return sorted;
  }

  /**
   * The release to move a vulnerable module to, from those the repositories serve, or the least
   * vulnerable when none is clean.
   *
   * @param db the advisories
   * @param name the module, as group:artifact
   * @param version the version the build resolves
   * @param releases every release the project's repositories list, lowest first; empty when they
   *     list none
   * @param served whether the repositories serve a release, as a build would ask for it
   * @return lowestClean, newestCleanPatch and leastVulnerable, each null when there is none;
   *     leastVulnerable is a map of its version and advisories
   */
  public static Map<String, Object> choose(
      Database db, String name, String version, List<String> releases, Predicate<String> served) {
    Map<String, Object> choice = new HashMap<>();
    choice.put("lowestClean", null);
    choice.put("newestCleanPatch", null);
    choice.put("leastVulnerable", null);
    List<String> later = later(db, name, version, releases);
    List<String> clean = later.stream().filter(release -> db.isClean(name, release)).toList();
    String lowest = firstServed(clean, served);
    if (lowest != null) {
      // Newest first; a release the firewall holds back gives way to the one below it, and
      // lowestClean, already served, ends the line when the tries run out.
      List<String> patches = new ArrayList<>();
      for (String release : clean) {
        if (Versions.same(release, lowest, 2) && Versions.ORDER.compare(release, lowest) > 0) {
          patches.add(release);
        }
      }
      Collections.reverse(patches);
      String newest = firstServed(patches, served);
      choice.put("lowestClean", lowest);
      choice.put("newestCleanPatch", newest == null ? lowest : newest);
      return choice;
    }
    int count = db.ids(name, version).size();
    List<Map.Entry<String, Set<String>>> fewer = new ArrayList<>();
    for (String release : later) {
      Set<String> advisories = db.suspected(name, release);
      if (advisories.size() < count) {
        fewer.add(Map.entry(release, advisories));
      }
    }
    // Fewest advisories first; the sort keeps version order among equals.
    fewer.sort(Comparator.comparingInt(entry -> entry.getValue().size()));
    for (Map.Entry<String, Set<String>> entry : fewer.subList(0, Math.min(TRIES, fewer.size()))) {
      if (served.test(entry.getKey())) {
        Map<String, Object> least = new LinkedHashMap<>();
        least.put("version", entry.getKey());
        least.put("advisories", entry.getValue());
        choice.put("leastVulnerable", least);
        break;
      }
    }
    return choice;
  }

  // The first of at most TRIES releases the repositories serve, or null.
  private static String firstServed(List<String> releases, Predicate<String> served) {
    for (String release : releases.subList(0, Math.min(TRIES, releases.size()))) {
      if (served.test(release)) {
        return release;
      }
    }
    return null;
  }

  private static List<?> list(Object value) {
    return value == null ? List.of() : (List<?>) value;
  }
}
