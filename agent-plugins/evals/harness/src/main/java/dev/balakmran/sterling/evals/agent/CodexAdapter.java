package dev.balakmran.sterling.evals.agent;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.process.Processes;
import dev.balakmran.sterling.evals.transcript.CodexTranscriptParser;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.workspace.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Runs Codex CLI headless: {@code codex exec --json} in the workspace-write sandbox, with the
 * plugin installed from a marketplace made for the run.
 *
 * <p>What Codex keeps (config, plugins, memories, rules, sessions) lives in {@code CODEX_HOME},
 * which a run points at {@code .codex} in the work directory. {@code HOME} stays as it is, since
 * Gradle, the JDK and git need it. The sign-in doesn't survive that, because Codex keeps it in
 * {@code CODEX_HOME}'s {@code auth.json}, so the run gets a copy of the user's, unless an API key
 * ({@code CODEX_API_KEY} or {@code OPENAI_API_KEY}) is in the environment. The copy is deleted when
 * the run ends. If Codex refreshed the token meanwhile, the refreshed file is written back to the
 * user's, but only when nothing else has changed it and the copy still looks like a sign-in.
 *
 * <p>The agent can write to the work directory, where it reports a broken task, and to the system's
 * temporary directories, where Gradle and the JDK need to. Codex's sandbox keeps a {@code .codex}
 * directory read-only inside every directory the agent can write to, so a home named {@code .codex}
 * can't be changed by the agent's commands, though it can read it, as it can read everything else
 * the sandbox lets it. A home anywhere else in a temporary directory would be writable.
 *
 * <p>The sandbox keeps {@code .git} read-only, which would make every commit fail, so the project's
 * {@code .git} is added as a writable directory of its own. The run's config turns the sandbox's
 * network access on, which Gradle needs to resolve dependencies and to reach a local repository.
 * The agent never runs outside the sandbox: there is no bypass flag. The config sets the approval
 * policy to {@code never}, so nobody is asked, the sandbox decides, and a command it blocks fails
 * with the reason where the agent can read it.
 *
 * <p>An isolated {@code CODEX_HOME} also changes the model and its reasoning effort, which then
 * come from Codex's own catalog, with a low effort for some models. The config pins the effort, so
 * a run reasons as much as a user's own would. The model is {@link #DEFAULT_MODEL} unless {@code
 * --model} names one.
 *
 * <p>Codex reads user-level skills from {@code ~/.agents/skills} whatever {@code CODEX_HOME} is.
 * The config turns each one it finds off, with Codex's {@code skills.config} setting, so the run
 * sees only the plugin's skills (and Codex's own). The user's files aren't touched.
 *
 * <p>Codex has no per-skill {@code allowed-tools}, so the permission audit isn't offered for it.
 */
public final class CodexAdapter implements AgentAdapter {
  /** The file next to the transcript that {@code --output-last-message} writes. */
  public static final String LAST_MESSAGE_FILE = "codex-last-message.txt";

  /** The marketplace the run installs the plugin from. */
  static final String MARKETPLACE = "sterling-eval";

  /** The plugin's name in its manifest. */
  static final String PLUGIN = "sterling";

  /**
   * The model a run asks for when none is named. A fresh {@code CODEX_HOME} falls back to the
   * catalog's own default, which in every try sent a shell command with no text in it and stopped
   * halfway through the adoption, where this one finishes it.
   */
  static final String DEFAULT_MODEL = "gpt-5.6-terra";

  private static final Duration TIMEOUT = Duration.ofMinutes(60);
  private static final Duration INSTALL_TIMEOUT = Duration.ofMinutes(3);
  private static final String CONFIG =
      """
      approval_policy = "never"
      model_reasoning_effort = "medium"

      [sandbox_workspace_write]
      network_access = true
      """;

  private final String executable;
  private final Path gradleUserHome;
  private final Path userHome;
  private final Path userSkills;
  private final boolean apiKey;

  /**
   * Creates an adapter that finds {@code codex} on the {@code PATH} and the user's sign-in where
   * Codex keeps it.
   *
   * @throws IllegalStateException if {@code codex} isn't on the {@code PATH}
   */
  public CodexAdapter() {
    this(
        Processes.find("codex")
            .orElseThrow(() -> new IllegalStateException("codex is not on PATH."))
            .toString(),
        GradleHome.find(),
        userHome(System.getenv("CODEX_HOME"), System.getProperty("user.home", ".")),
        Path.of(System.getProperty("user.home", "."), ".agents", "skills"),
        System.getenv("CODEX_API_KEY") != null || System.getenv("OPENAI_API_KEY") != null);
  }

  /**
   * Creates an adapter for a given executable.
   *
   * @param executable the program to run
   * @param gradleUserHome Gradle's user home, which the sandbox lets the agent write to
   * @param userHome the user's own Codex home, whose {@code auth.json} a run copies
   * @param userSkills the directory of the user-level skills Codex reads, which a run turns off
   * @param apiKey whether an API key is in the environment, which a run uses instead of the copy
   */
  public CodexAdapter(
      String executable, Path gradleUserHome, Path userHome, Path userSkills, boolean apiKey) {
    this.executable = executable;
    this.gradleUserHome = gradleUserHome;
    this.userHome = userHome;
    this.userSkills = userSkills;
    this.apiKey = apiKey;
  }

  // Codex's own rule: CODEX_HOME when it is set, else .codex in the user's home.
  static Path userHome(@Nullable String variable, String home) {
    return variable != null && !variable.isBlank() ? Path.of(variable) : Path.of(home, ".codex");
  }

  @Override
  public String name() {
    return "codex";
  }

  @Override
  public String defaultModel() {
    return DEFAULT_MODEL;
  }

  @Override
  public boolean headless() {
    return true;
  }

  /**
   * The command line for a run.
   *
   * <p>The agent may write to the project, its {@code .git}, the work directory (where it reports a
   * broken task) and Gradle's user home.
   *
   * @param context the run
   * @return the program and its arguments
   */
  public List<String> command(RunContext context) {
    List<String> command = new ArrayList<>();
    command.addAll(List.of(executable, "exec", "--json", "--ephemeral"));
    command.addAll(List.of("-C", context.project().toString()));
    command.addAll(List.of("--sandbox", "workspace-write"));
    command.addAll(List.of("--add-dir", context.project().resolve(".git").toString()));
    command.addAll(List.of("--add-dir", context.work().toString()));
    command.addAll(List.of("--add-dir", gradleUserHome.toString()));
    command.addAll(
        List.of("--output-last-message", context.work().resolve(LAST_MESSAGE_FILE).toString()));
    String model = context.model();
    command.addAll(List.of("--model", model != null ? model : DEFAULT_MODEL));
    command.add(context.prompt());
    return command;
  }

  /**
   * The environment variables added for a run: Codex's own state in the work directory, and the
   * advisory database when the fixture has one.
   *
   * @param context the run
   * @return the variables
   */
  public Map<String, String> environment(RunContext context) {
    Map<String, String> environment = new LinkedHashMap<>();
    environment.put("CODEX_HOME", home(context).toString());
    Path osv = context.osv();
    if (osv != null) {
      environment.put("STERLING_OSV_DATABASE", osv.toString());
    }
    return environment;
  }

  /**
   * The commands that put the plugin in the run's Codex home: add the run's marketplace, then
   * install the plugin from it.
   *
   * @param context the run
   * @return the two commands, to run in order
   */
  public List<List<String>> installCommands(RunContext context) {
    return List.of(
        List.of(executable, "plugin", "marketplace", "add", marketplace(context).toString()),
        List.of(executable, "plugin", "add", PLUGIN + "@" + MARKETPLACE));
  }

  private static Path home(RunContext context) {
    return context.work().resolve(".codex");
  }

  // Inside the home, so the sandbox keeps it read-only too.
  private static Path marketplace(RunContext context) {
    return home(context).resolve("marketplace");
  }

  /**
   * Writes what Codex needs before it starts: the run's config, a copy of the user's sign-in, and a
   * marketplace that offers the plugin.
   *
   * <p>A marketplace's plugins must sit inside it, at a path relative to it, so the plugin is
   * copied there; an absolute path to it isn't accepted.
   *
   * @param context the run
   * @return the copy of the user's sign-in, or null when there is none to make
   * @throws IOException if a file or directory can't be written
   */
  @Nullable AuthCopy prepare(RunContext context) throws IOException {
    Path home = home(context);
    Files.createDirectories(home);
    // Gradle creates it anyway; the sandbox can only let the agent write to one that exists.
    Files.createDirectories(gradleUserHome);
    Files.writeString(home.resolve("config.toml"), config(), StandardCharsets.UTF_8);
    Path marketplace = marketplace(context);
    Trees.copy(context.plugin(), marketplace.resolve("plugins").resolve(PLUGIN), path -> false);
    Path manifests = Files.createDirectories(marketplace.resolve(".agents").resolve("plugins"));
    Json.write(
        manifests.resolve("marketplace.json"),
        Map.of(
            "name",
            MARKETPLACE,
            "plugins",
            List.of(
                Map.of(
                    "name",
                    PLUGIN,
                    "source",
                    Map.of("source", "local", "path", "./plugins/" + PLUGIN),
                    "policy",
                    Map.of("installation", "AVAILABLE", "authentication", "ON_INSTALL"),
                    "category",
                    "Coding"))));
    return apiKey ? null : AuthCopy.make(userHome.resolve("auth.json"), home.resolve("auth.json"));
  }

  // The run's config.toml: the fixed settings, then one entry per user-level skill to turn off.
  String config() throws IOException {
    StringBuilder config = new StringBuilder(CONFIG);
    for (Path skill : skillFiles()) {
      config
          .append("\n[[skills.config]]\npath = ")
          .append(tomlString(skill.toString()))
          .append("\nenabled = false\n");
    }
    return config.toString();
  }

  // Each SKILL.md under the user's skills, also by its real path in case the directory is a link.
  // What can't be read (a broken link, a loop, a locked folder) is skipped, not a reason to fail.
  private Set<Path> skillFiles() throws IOException {
    Set<Path> found = new TreeSet<>();
    if (!Files.isDirectory(userSkills)) {
      return found;
    }
    Files.walkFileTree(
        userSkills,
        Set.of(FileVisitOption.FOLLOW_LINKS),
        4,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            if (attributes.isRegularFile() && file.endsWith("SKILL.md")) {
              found.add(file.toAbsolutePath().normalize());
              try {
                found.add(file.toRealPath());
              } catch (IOException e) {
                // The path as found is still turned off.
              }
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path file, IOException failure) {
            return FileVisitResult.CONTINUE;
          }
        });
    return found;
  }

  // A TOML basic string.
  static String tomlString(String value) {
    return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  /** The user's sign-in, copied into a run's Codex home. */
  static final class AuthCopy {
    private final Path original;
    private final Path copy;
    // What the copy held when it was made.
    private final byte[] copied;

    private AuthCopy(Path original, Path copy, byte[] copied) {
      this.original = original;
      this.copy = copy;
      this.copied = copied;
    }

    /**
     * Copies the user's sign-in, created readable by its owner only, so it is never open to others
     * even for a moment.
     *
     * @param original the user's own {@code auth.json}
     * @param copy where to put the run's
     * @return the copy, or null when the user has no {@code auth.json}
     * @throws IOException if the copy can't be written
     */
    static @Nullable AuthCopy make(Path original, Path copy) throws IOException {
      if (!Files.isRegularFile(original)) {
        return null;
      }
      byte[] bytes = Files.readAllBytes(original);
      Files.deleteIfExists(copy);
      if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
        Files.createFile(
            copy,
            PosixFilePermissions.asFileAttribute(
                Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
      }
      try {
        Files.write(copy, bytes);
      } catch (IOException | RuntimeException e) {
        Files.deleteIfExists(copy);
        throw e;
      }
      return new AuthCopy(original, copy, bytes);
    }

    /**
     * Ends the copy's use: keeps the user's sign-in valid if Codex refreshed it, then deletes the
     * copy, whatever happens on the way.
     *
     * <p>A refresh token can be used once, so a copy that was refreshed would leave the user's
     * original useless. The original is overwritten only when it still holds what the copy was made
     * from and the copy is still a sign-in: a JSON object that has every field the original had.
     * Anything else in the copy is left unused.
     *
     * @throws IOException if a file can't be read, written or deleted
     */
    void finish() throws IOException {
      try {
        if (Files.isRegularFile(copy)) {
          byte[] now = Files.readAllBytes(copy);
          if (!Arrays.equals(now, copied)
              && refreshed(now)
              && Files.isRegularFile(original)
              && Arrays.equals(Files.readAllBytes(original), copied)) {
            Files.write(original, now);
          }
        }
      } finally {
        Files.deleteIfExists(copy);
      }
    }

    // Whether the bytes are a sign-in with at least the fields the copy had.
    private boolean refreshed(byte[] now) {
      try {
        JsonNode before = Json.tree(new String(copied, StandardCharsets.UTF_8));
        JsonNode after = Json.tree(new String(now, StandardCharsets.UTF_8));
        if (!before.isObject() || !after.isObject()) {
          return false;
        }
        return before.propertyNames().stream().allMatch(after::has);
      } catch (IOException | RuntimeException e) {
        return false;
      }
    }
  }

  @Override
  public AgentResult run(RunContext context) throws IOException, InterruptedException {
    @Nullable AuthCopy auth = prepare(context);
    try {
      Map<String, String> environment = environment(context);
      for (List<String> install : installCommands(context)) {
        Processes.Captured done =
            Processes.capture(install, context.project(), environment, INSTALL_TIMEOUT);
        if (done.exitCode() != 0) {
          throw new IOException(
              "'%s' failed with exit code %d: %s"
                  .formatted(
                      String.join(" ", install.subList(1, install.size())),
                      done.exitCode(),
                      done.stderr().isBlank() ? done.stdout().strip() : done.stderr().strip()));
        }
      }
      Path stdout = context.work().resolve("transcript.jsonl");
      Path stderr = context.work().resolve("raw-agent.log");
      long start = System.nanoTime();
      int code =
          Processes.run(command(context), context.project(), environment, stdout, stderr, TIMEOUT);
      long wallTimeMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
      return new AgentResult(code, wallTimeMs, stdout, stderr);
    } finally {
      if (auth != null) {
        auth.finish();
      }
    }
  }

  @Override
  public NormalizedTranscript parse(AgentResult result) throws IOException {
    return CodexTranscriptParser.parse(
        result.stdout(),
        result.stdout().resolveSibling(LAST_MESSAGE_FILE),
        result.wallTimeMs(),
        result.exitCode());
  }
}
