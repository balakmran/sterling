package dev.balakmran.sterling.evals.workspace;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.balakmran.sterling.evals.Json;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Embedded HTTP Maven repository server for eval runs, serving files from {@code .eval/maven-repo/}
 * on an ephemeral loopback port with optional per-artifact status overrides from {@code
 * .eval/server.json}.
 *
 * <p>A jar is served from its file or, when the repository holds a {@code <jar>.src/} directory
 * instead, built from the Java sources in it when the server starts.
 *
 * <p>A fixture uses this to simulate repository firewalls (such as returning {@code 200} on {@code
 * HEAD} and {@code 403} on {@code GET} for a quarantined release) or deterministic upgrades without
 * external network dependencies.
 */
public final class MockMavenServer implements AutoCloseable {
  /** Directory inside a fixture's {@code .eval/} holding mock Maven artifacts. */
  public static final String REPO_DIR = "maven-repo";

  /** File inside a fixture's {@code .eval/} holding per-artifact response rules. */
  public static final String CONFIG_FILE = "server.json";

  private final HttpServer server;
  private final ExecutorService executor;
  private final Path root;
  private final Map<String, byte[]> jars;
  private final Config config;
  private final AtomicBoolean closed = new AtomicBoolean();

  /**
   * Per-artifact HTTP status overrides for {@code HEAD} and {@code GET} requests.
   *
   * @param group Maven group ID (dot-separated, such as {@code com.example})
   * @param artifact Maven artifact ID
   * @param version artifact version string
   * @param file direct filename in that version directory, or {@code *} to match any direct file
   * @param head HTTP status code to return on {@code HEAD}, or null to serve from disk
   * @param get HTTP status code to return on {@code GET}, or null to serve from disk
   */
  public record Rule(
      String group,
      String artifact,
      String version,
      String file,
      @Nullable Integer head,
      @Nullable Integer get) {

    /** Validates coordinates, filename pattern, and status code bounds. */
    public Rule {
      requireGroup(group);
      requireSegment(artifact, "artifact");
      requireSegment(version, "version");
      if (!file.equals("*")) {
        requireSegment(file, "file");
      }
      if (head == null && get == null) {
        throw new IllegalArgumentException("Rule must set at least one of head or get.");
      }
      validateStatus(head, "head");
      validateStatus(get, "get");
    }

    /**
     * Whether this rule matches a repository-relative request path (without a leading slash).
     *
     * @param relativePath the path under the repository root
     * @return true if the path points directly to the named file (or any direct file for {@code *})
     *     under this rule's coordinate directory
     */
    public boolean matches(String relativePath) {
      String prefix = group.replace('.', '/') + "/" + artifact + "/" + version + "/";
      if (!relativePath.startsWith(prefix)) {
        return false;
      }
      String remainder = relativePath.substring(prefix.length());
      if (remainder.isEmpty() || remainder.indexOf('/') >= 0) {
        return false;
      }
      return file.equals("*") || file.equals(remainder);
    }

    private static void requireGroup(String value) {
      if (value.isBlank()) {
        throw new IllegalArgumentException("Rule field 'group' must not be blank.");
      }
      for (int i = 0; i < value.length(); i++) {
        char c = value.charAt(i);
        if (Character.isWhitespace(c) || c == '/' || c == '\\' || c == '\0') {
          throw new IllegalArgumentException("Rule field 'group' contains an invalid character.");
        }
      }
      for (String segment : value.split("\\.", -1)) {
        if (segment.isEmpty()) {
          throw new IllegalArgumentException("Rule field 'group' must have non-empty segments.");
        }
      }
    }

    private static void requireSegment(String value, String field) {
      if (value.isBlank()
          || value.equals(".")
          || value.equals("..")
          || value.indexOf('/') >= 0
          || value.indexOf('\\') >= 0
          || value.indexOf('\0') >= 0) {
        throw new IllegalArgumentException(
            "Rule field '" + field + "' must be a single safe path segment.");
      }
    }

    private static void validateStatus(@Nullable Integer status, String field) {
      if (status != null && (status < 200 || status > 599)) {
        throw new IllegalArgumentException(
            "Rule field '" + field + "' must be an HTTP status between 200 and 599.");
      }
    }
  }

  /**
   * Parsed contents of {@code .eval/server.json}.
   *
   * @param rules ordered response override rules; the first matching rule wins
   */
  public record Config(List<Rule> rules) {
    /** Empty configuration with no override rules. */
    public static final Config EMPTY = new Config(List.of());

    /** Copies the rule list defensively. */
    public Config {
      rules = List.copyOf(rules);
    }

    /**
     * Reads server configuration from a JSON file.
     *
     * @param file path to {@code server.json}
     * @return the parsed configuration
     * @throws IOException if the file cannot be read, is not valid JSON, or violates the schema
     */
    public static Config read(Path file) throws IOException {
      JsonNode root;
      try {
        root = Json.tree(Files.readString(file, StandardCharsets.UTF_8));
      } catch (IOException e) {
        throw new IOException(file + ": " + e.getMessage(), e);
      }
      if (!root.isObject()) {
        throw new IOException(file + ": expected a JSON object.");
      }
      JsonNode rulesNode = root.path("rules");
      if (rulesNode.isMissingNode() || rulesNode.isNull()) {
        return EMPTY;
      }
      if (!rulesNode.isArray()) {
        throw new IOException(file + ": 'rules' must be an array.");
      }
      List<Rule> parsed = new ArrayList<>();
      for (JsonNode entry : rulesNode) {
        if (!entry.isObject()) {
          throw new IOException(file + ": each entry in 'rules' must be a JSON object.");
        }
        String group = requireString(entry, "group", file);
        String artifact = requireString(entry, "artifact", file);
        String version = requireString(entry, "version", file);
        String targetFile = requireString(entry, "file", file);
        @Nullable Integer head = optionalInt(entry, "head", file);
        @Nullable Integer get = optionalInt(entry, "get", file);
        try {
          parsed.add(new Rule(group, artifact, version, targetFile, head, get));
        } catch (IllegalArgumentException e) {
          throw new IOException(file + ": " + e.getMessage(), e);
        }
      }
      return new Config(parsed);
    }

    private static String requireString(JsonNode node, String field, Path file) throws IOException {
      JsonNode value = node.path(field);
      if (!value.isString()) {
        throw new IOException(file + ": rule field '" + field + "' must be a string.");
      }
      return value.asString("");
    }

    private static @Nullable Integer optionalInt(JsonNode node, String field, Path file)
        throws IOException {
      JsonNode value = node.path(field);
      if (value.isMissingNode() || value.isNull()) {
        return null;
      }
      if (!value.isIntegralNumber() || !value.canConvertToInt()) {
        throw new IOException(file + ": rule field '" + field + "' must be an integer.");
      }
      return value.asInt();
    }
  }

  private MockMavenServer(
      HttpServer server,
      ExecutorService executor,
      Path root,
      Map<String, byte[]> jars,
      Config config) {
    this.server = server;
    this.executor = executor;
    this.root = root;
    this.jars = jars;
    this.config = config;
  }

  /**
   * Whether a fixture configures a mock Maven repository or server rules.
   *
   * @param fixture the fixture directory
   * @return true when {@code .eval/maven-repo/} or {@code .eval/server.json} exists
   */
  public static boolean isConfigured(Path fixture) {
    Path eval = fixture.resolve(".eval");
    return Files.isDirectory(eval.resolve(REPO_DIR))
        || Files.isRegularFile(eval.resolve(CONFIG_FILE));
  }

  /**
   * Reads a fixture's mock server rules and checks that its jars build, so a broken {@code
   * server.json} or jar source is found before a run starts.
   *
   * @param fixture the fixture directory
   * @return the rules, {@link Config#EMPTY} when the fixture has {@code .eval/maven-repo/} but no
   *     {@code .eval/server.json}, or null when it has neither
   * @throws IOException if {@code server.json} can't be read or is invalid, or a jar can't be built
   *     from its sources
   */
  public static @Nullable Config configOf(Path fixture) throws IOException {
    if (!isConfigured(fixture)) {
      return null;
    }
    SourceJars.build(fixture.resolve(".eval").resolve(REPO_DIR));
    Path configFile = fixture.resolve(".eval").resolve(CONFIG_FILE);
    return Files.isRegularFile(configFile) ? Config.read(configFile) : Config.EMPTY;
  }

  /**
   * Starts a mock Maven server for a fixture if it configures one.
   *
   * @param fixture the fixture directory
   * @return the running server, or null when the fixture has neither {@code .eval/maven-repo/} nor
   *     {@code .eval/server.json}
   * @throws IOException if {@code server.json} is invalid, a jar can't be built from its sources or
   *     the server cannot bind
   */
  public static @Nullable MockMavenServer startIfConfigured(Path fixture) throws IOException {
    @Nullable Config config = configOf(fixture);
    return config == null ? null : startFor(fixture, config);
  }

  /**
   * Starts a mock Maven server serving a fixture's {@code .eval/maven-repo/} with rules already
   * read by {@link #configOf(Path)}.
   *
   * @param fixture the fixture directory
   * @param config the fixture's rules
   * @return the running server bound to {@code 127.0.0.1} on an ephemeral port
   * @throws IOException if a jar can't be built from its sources or the server socket cannot bind
   */
  public static MockMavenServer startFor(Path fixture, Config config) throws IOException {
    return start(fixture.resolve(".eval").resolve(REPO_DIR), config);
  }

  /**
   * Starts a mock Maven server serving files from {@code repositoryRoot} with {@code config}.
   *
   * @param repositoryRoot directory containing Maven repository layout
   * @param config per-artifact response rules
   * @return the running server bound to {@code 127.0.0.1} on an ephemeral port
   * @throws IOException if a jar can't be built from its sources or the server socket cannot bind
   */
  public static MockMavenServer start(Path repositoryRoot, Config config) throws IOException {
    Path root = repositoryRoot.toAbsolutePath().normalize();
    Map<String, byte[]> jars = SourceJars.build(root);
    // Explicit IPv4 loopback prevents IPv6-only binding when URLs use 127.0.0.1.
    InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
    HttpServer http = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    http.setExecutor(executor);
    MockMavenServer instance = new MockMavenServer(http, executor, root, jars, config);
    http.createContext("/", instance::handle);
    http.start();
    return instance;
  }

  /**
   * The root URI of this server, ending with a trailing slash.
   *
   * @return {@code http://127.0.0.1:<port>/}
   */
  public URI uri() {
    return URI.create("http://127.0.0.1:" + port() + "/");
  }

  /**
   * The ephemeral port this server is bound to.
   *
   * @return the port number
   */
  public int port() {
    return server.getAddress().getPort();
  }

  /** Stops the HTTP server and shuts down its executor; safe to call more than once. */
  @Override
  public void close() {
    if (closed.compareAndSet(false, true)) {
      server.stop(0);
      executor.shutdownNow();
    }
  }

  private void handle(HttpExchange exchange) throws IOException {
    try {
      String method = exchange.getRequestMethod();
      boolean head = "HEAD".equals(method);
      if (!head && !"GET".equals(method)) {
        exchange.getResponseHeaders().set("Allow", "GET, HEAD");
        exchange.sendResponseHeaders(405, -1);
        return;
      }
      @Nullable String rawPath = exchange.getRequestURI().getPath();
      if (rawPath == null || !rawPath.startsWith("/")) {
        exchange.sendResponseHeaders(400, -1);
        return;
      }
      String relative = rawPath.substring(1);
      if (relative.isEmpty() || !isSafeRelativePath(relative)) {
        exchange.sendResponseHeaders(404, -1);
        return;
      }
      @Nullable Rule matched = firstMatch(relative);
      byte @Nullable [] body = read(relative);
      @Nullable Integer override = matched == null ? null : (head ? matched.head() : matched.get());
      int status = override != null ? override : body == null ? 404 : 200;
      send(exchange, head, status, relative, status == 200 ? body : null);
    } finally {
      exchange.close();
    }
  }

  private byte @Nullable [] read(String relative) throws IOException {
    byte @Nullable [] built = jars.get(relative);
    if (built != null) {
      return built;
    }
    Path file = root.resolve(relative).normalize();
    return file.startsWith(root) && Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
  }

  private static void send(
      HttpExchange exchange, boolean head, int status, String path, byte @Nullable [] body)
      throws IOException {
    if (body != null) {
      exchange.getResponseHeaders().set("Content-Type", contentType(path));
      if (head) {
        exchange.getResponseHeaders().set("Content-Length", Integer.toString(body.length));
      }
    }
    if (head || body == null || body.length == 0) {
      exchange.sendResponseHeaders(status, -1);
    } else {
      exchange.sendResponseHeaders(status, body.length);
      exchange.getResponseBody().write(body);
    }
  }

  private @Nullable Rule firstMatch(String relativePath) {
    for (Rule rule : config.rules()) {
      if (rule.matches(relativePath)) {
        return rule;
      }
    }
    return null;
  }

  private static boolean isSafeRelativePath(String relative) {
    if (relative.indexOf('\\') >= 0 || relative.indexOf('\0') >= 0 || relative.contains("//")) {
      return false;
    }
    for (String segment : relative.split("/", -1)) {
      if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
        return false;
      }
    }
    return true;
  }

  private static String contentType(String path) {
    String name = path.toLowerCase(Locale.ROOT);
    if (name.endsWith(".xml") || name.endsWith(".pom")) {
      return "application/xml";
    }
    if (name.endsWith(".jar")) {
      return "application/java-archive";
    }
    if (name.endsWith(".sha1")
        || name.endsWith(".sha256")
        || name.endsWith(".sha512")
        || name.endsWith(".md5")) {
      return "text/plain";
    }
    return "application/octet-stream";
  }
}
