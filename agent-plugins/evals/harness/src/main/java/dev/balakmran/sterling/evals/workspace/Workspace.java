package dev.balakmran.sterling.evals.workspace;

import dev.balakmran.sterling.evals.Repo;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.StoredConfig;
import org.jspecify.annotations.Nullable;

/**
 * Builds the project an agent works on: a fixture with this repository's Gradle wrapper and a git
 * history, ready to run without a network the skills can't reach.
 *
 * <p>A fixture may carry a {@code .eval/} directory of its own instructions, which never reaches
 * the agent:
 *
 * <ul>
 *   <li>{@code .eval/osv/*.json}: advisories, packed into a database outside the project.
 *   <li>{@code .eval/maven-repo/} and {@code .eval/server.json}: mock Maven repository and server
 *       rules served outside the project; never copied to the project.
 *   <li>{@code .eval/budget.json}: how much the graders allow the run; read from the fixture, so
 *       never copied to the project.
 *   <li>{@code .eval/change/}: files to lay over the project on a {@code feature} branch (or the
 *       branch named in {@code .eval/change-branch.txt}) after the initial commit, committed with
 *       the first line of {@code .eval/change-message.txt} and tagged {@code eval-start}.
 * </ul>
 */
public final class Workspace {
  /** The marker a fixture's settings files carry where the throwaway repository goes. */
  public static final String REPOSITORY_MARKER = "// @sterling-eval-repo";

  /** The marker a fixture's build files carry where the mock Maven server URL goes. */
  public static final String MAVEN_REPOSITORY_MARKER = "// @sterling-eval-maven-repo";

  /** The author of every commit the harness makes. */
  public static final PersonIdent AUTHOR = new PersonIdent("Eval", "eval@example.com");

  private static final Pattern DEPENDENCY_MANAGEMENT =
      Pattern.compile("(id\\(\"io\\.spring\\.dependency-management\"\\) version \"1\\.1\\.7\")");
  private static final List<String> SETTINGS = List.of("settings.gradle.kts", "settings.gradle");
  private static final List<String> BUILDS = List.of("build.gradle.kts", "build.gradle");
  private static final String DEFAULT_CHANGE_BRANCH = "feature";
  private static final String DEFAULT_CHANGE_MESSAGE = "feat: change";

  private Workspace() {}

  /** A modification the harness applies to the prepared project while setting it up. */
  @FunctionalInterface
  public interface ProjectMutation {
    /**
     * Modifies {@code project} in place.
     *
     * @param project the project directory
     * @throws IOException if reading or writing fails
     */
    void apply(Path project) throws IOException;
  }

  /**
   * What {@link #prepare} needs.
   *
   * @param repo the repository whose wrapper the project borrows
   * @param fixture the fixture's directory
   * @param skill the skill under test
   * @param version the Sterling version a skill applies
   * @param profile {@code sterling.profile} to set, or null to keep the fixture's own
   * @param mavenRepository the throwaway repository holding the simulated release, or null when the
   *     released plugin is used
   * @param mavenServer the embedded mock Maven repository URL, or null when the fixture doesn't use
   *     one
   * @param work the run's work directory, which gets {@code project/} and {@code osv.zip}
   * @param beforeCommit optional mutation applied before the initial commit
   * @param afterCommit optional mutation applied after the initial commit, leaving dirty changes
   */
  public record Request(
      Repo repo,
      Path fixture,
      String skill,
      String version,
      @Nullable String profile,
      @Nullable Path mavenRepository,
      @Nullable URI mavenServer,
      Path work,
      @Nullable ProjectMutation beforeCommit,
      @Nullable ProjectMutation afterCommit) {

    /**
     * Creates a request without harness-supplied pre- or post-commit mutations.
     *
     * @param repo the repository whose wrapper the project borrows
     * @param fixture the fixture's directory
     * @param skill the skill under test
     * @param version the Sterling version a skill applies
     * @param profile {@code sterling.profile} to set, or null to keep the fixture's own
     * @param mavenRepository the throwaway repository holding the simulated release, or null when
     *     the released plugin is used
     * @param mavenServer the embedded mock Maven repository URL, or null when the fixture doesn't
     *     use one
     * @param work the run's work directory, which gets {@code project/} and {@code osv.zip}
     */
    public Request(
        Repo repo,
        Path fixture,
        String skill,
        String version,
        @Nullable String profile,
        @Nullable Path mavenRepository,
        @Nullable URI mavenServer,
        Path work) {
      this(repo, fixture, skill, version, profile, mavenRepository, mavenServer, work, null, null);
    }
  }

  /**
   * The project that was built.
   *
   * @param project the project directory, a git repository
   * @param osv the advisory database, or null when the fixture has none
   */
  public record Prepared(Path project, @Nullable Path osv) {}

  /**
   * Builds the project in {@code <work>/project}.
   *
   * @param request what to build
   * @return the project and its advisory database
   * @throws IOException if a file can't be copied or written
   * @throws IllegalStateException if the {@code conventions} skill's fixture isn't the shape the
   *     setup expects
   */
  public static Prepared prepare(Request request) throws IOException {
    Path project = request.work().resolve("project");
    Files.createDirectories(project);
    Trees.copy(request.fixture(), project, Workspace::isHarnessOnly);
    copyWrapper(request.repo().root(), project);
    @Nullable Path mavenRepository = request.mavenRepository();
    if (mavenRepository != null) {
      rewriteRepositoryMarker(project, mavenRepository);
    }
    @Nullable URI mavenServer = request.mavenServer();
    if (mavenServer != null) {
      rewriteMavenRepositoryMarker(project, mavenServer);
    }
    if (request.skill().equals("conventions")) {
      applySterling(project, request.version());
    }
    @Nullable String profile = request.profile();
    if (profile != null) {
      appendProperty(project, "sterling.profile=" + profile);
    }
    @Nullable ProjectMutation beforeCommit = request.beforeCommit();
    if (beforeCommit != null) {
      beforeCommit.apply(project);
    }
    deleteIfEmpty(project.resolve(".eval"));
    @Nullable Path osv = packAdvisories(project, request.work().resolve("osv.zip"));
    commitProject(project);
    @Nullable ProjectMutation afterCommit = request.afterCommit();
    if (afterCommit != null) {
      afterCommit.apply(project);
    }
    return new Prepared(project, osv);
  }

  /**
   * Prepares a standalone synthetic project repository without copying a Gradle fixture or wrapper.
   *
   * @param work the run's work directory, which gets {@code project/}
   * @param writer writes the synthetic project's files before the initial commit
   * @return the prepared project with a clean git commit and null advisory database
   * @throws IOException if creating the directory, writing files, or committing fails
   */
  public static Prepared prepareSynthetic(Path work, ProjectMutation writer) throws IOException {
    Path project = work.resolve("project");
    Files.createDirectories(project);
    writer.apply(project);
    commitProject(project);
    return new Prepared(project, null);
  }

  private static boolean isHarnessOnly(Path relative) {
    return relative.equals(Path.of(".eval", "budget.json"))
        || relative.equals(Path.of(".eval", MockMavenServer.CONFIG_FILE))
        || relative.equals(Path.of(".eval", MockMavenServer.REPO_DIR));
  }

  // Both scripts, and the wrapper's jar; the fixture's own properties pin a Gradle when it has
  // them.
  private static void copyWrapper(Path repoRoot, Path project) throws IOException {
    for (String script : List.of("gradlew", "gradlew.bat")) {
      Path target = project.resolve(script);
      Files.copy(repoRoot.resolve(script), target, StandardCopyOption.REPLACE_EXISTING);
      Trees.makeExecutable(target);
    }
    Path wrapper = project.resolve("gradle").resolve("wrapper");
    Files.createDirectories(wrapper);
    Path source = repoRoot.resolve("gradle").resolve("wrapper");
    Files.copy(
        source.resolve("gradle-wrapper.jar"),
        wrapper.resolve("gradle-wrapper.jar"),
        StandardCopyOption.REPLACE_EXISTING);
    Path properties = wrapper.resolve("gradle-wrapper.properties");
    if (!Files.exists(properties)) {
      Files.copy(source.resolve("gradle-wrapper.properties"), properties);
    }
  }

  /**
   * Points every settings file's {@value #REPOSITORY_MARKER} at a repository. A Kotlin DSL file
   * gets {@code maven { url = uri("...") }} and a Groovy one {@code maven { url = uri('...') }}.
   *
   * @param project the project directory
   * @param repository the repository's directory
   * @throws IOException if a file can't be rewritten
   */
  public static void rewriteRepositoryMarker(Path project, Path repository) throws IOException {
    String uri = repository.toUri().toString();
    rewriteMarker(
        project,
        SETTINGS,
        REPOSITORY_MARKER,
        kts -> {
          String quote = kts ? "\"" : "'";
          return "maven { url = uri(" + quote + uri + quote + ") }";
        });
  }

  /**
   * Points every build file's {@value #MAVEN_REPOSITORY_MARKER} at an HTTP mock Maven server. A
   * Kotlin DSL file gets {@code maven { url = uri("..."); isAllowInsecureProtocol = true }} and a
   * Groovy one {@code maven { url = uri('...'); allowInsecureProtocol = true }}.
   *
   * @param project the project directory
   * @param repository the mock Maven server's root URI
   * @throws IOException if a file can't be rewritten
   */
  public static void rewriteMavenRepositoryMarker(Path project, URI repository) throws IOException {
    String uri = repository.toString();
    rewriteMarker(
        project,
        BUILDS,
        MAVEN_REPOSITORY_MARKER,
        kts ->
            kts
                ? "maven { url = uri(\"" + uri + "\"); isAllowInsecureProtocol = true }"
                : "maven { url = uri('" + uri + "'); allowInsecureProtocol = true }");
  }

  private static void rewriteMarker(
      Path project,
      List<String> filenames,
      String marker,
      Function<Boolean, String> declarationForKts)
      throws IOException {
    try (Stream<Path> files = Files.walk(project)) {
      for (Path file :
          files
              .filter(file -> Files.isRegularFile(file) && filenames.contains(Trees.name(file)))
              .toList()) {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        if (!text.contains(marker)) {
          continue;
        }
        String declaration = declarationForKts.apply(Trees.name(file).endsWith(".kts"));
        Files.writeString(file, text.replace(marker, declaration), StandardCharsets.UTF_8);
      }
    }
  }

  // The skill applies to a project that already has Sterling, here at STRICT.
  private static void applySterling(Path project, String version) throws IOException {
    Path build = project.resolve("build.gradle.kts");
    String text = Files.readString(build, StandardCharsets.UTF_8);
    Matcher matcher = DEPENDENCY_MANAGEMENT.matcher(text);
    if (!matcher.find()) {
      throw new IllegalStateException(
          "conventions: " + build + " has no io.spring.dependency-management plugin to add after.");
    }
    String applied =
        matcher.replaceFirst(
            "$1\n    id(\"dev.balakmran.sterling\") version \""
                + Matcher.quoteReplacement(version)
                + "\"");
    Files.writeString(build, applied, StandardCharsets.UTF_8);
    appendProperty(project, "sterling.profile=strict");
  }

  private static void appendProperty(Path project, String line) throws IOException {
    Path properties = project.resolve("gradle.properties");
    String existing =
        Files.exists(properties) ? Files.readString(properties, StandardCharsets.UTF_8) : "";
    String separator = existing.isEmpty() || existing.endsWith("\n") ? "" : "\n";
    Files.writeString(properties, existing + separator + line + "\n", StandardCharsets.UTF_8);
  }

  // A frozen advisory database outside the project, so new advisories never change the result.
  private static @Nullable Path packAdvisories(Path project, Path zip) throws IOException {
    Path eval = project.resolve(".eval");
    Path osv = eval.resolve("osv");
    if (!Files.isDirectory(osv)) {
      return null;
    }
    List<Path> advisories;
    try (Stream<Path> files = Files.list(osv)) {
      advisories = files.filter(f -> Trees.name(f).endsWith(".json")).sorted().toList();
    }
    try (OutputStream out = Files.newOutputStream(zip);
        ZipOutputStream zipped = new ZipOutputStream(out)) {
      for (Path advisory : advisories) {
        // A fixed time keeps the archive the same from one run to the next.
        ZipEntry entry = new ZipEntry(Trees.name(advisory));
        entry.setTime(0);
        zipped.putNextEntry(entry);
        Files.copy(advisory, zipped);
        zipped.closeEntry();
      }
    }
    Trees.delete(osv);
    deleteIfEmpty(eval);
    return zip;
  }

  private static void deleteIfEmpty(Path directory) throws IOException {
    if (!Files.isDirectory(directory)) {
      return;
    }
    try (Stream<Path> left = Files.list(directory)) {
      if (left.findAny().isEmpty()) {
        Files.delete(directory);
      }
    }
  }

  // One commit on main, and when the fixture has a change to measure, a feature branch with it.
  private static void commitProject(Path project) throws IOException {
    try (Git git = Git.init().setDirectory(project.toFile()).setInitialBranch("main").call()) {
      StoredConfig config = git.getRepository().getConfig();
      config.setString("user", null, "name", AUTHOR.getName());
      config.setString("user", null, "email", AUTHOR.getEmailAddress());
      config.save();
      commitAll(git, "chore: initial project");
      Path change = project.resolve(".eval").resolve("change");
      if (Files.isDirectory(change)) {
        String branch = changeBranch(project);
        String message = changeMessage(project);
        if (!branch.equals("main")) {
          git.checkout().setCreateBranch(true).setName(branch).call();
        }
        Trees.copy(change, project, relative -> false);
        Trees.delete(project.resolve(".eval"));
        commitAll(git, message);
        git.tag().setName("eval-start").setAnnotated(false).call();
      }
    } catch (GitAPIException e) {
      throw new IOException("Couldn't create the project's git history: " + e.getMessage(), e);
    }
  }

  private static String changeBranch(Path project) throws IOException {
    return evalFirstLine(project, "change-branch.txt", DEFAULT_CHANGE_BRANCH);
  }

  private static String changeMessage(Path project) throws IOException {
    return evalFirstLine(project, "change-message.txt", DEFAULT_CHANGE_MESSAGE);
  }

  private static String evalFirstLine(Path project, String name, String fallback)
      throws IOException {
    Path file = project.resolve(".eval").resolve(name);
    if (!Files.isRegularFile(file)) {
      return fallback;
    }
    return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
        .filter(line -> !line.isBlank())
        .findFirst()
        .orElse(fallback)
        .strip();
  }

  // git add -A, then commit.
  private static void commitAll(Git git, String message) throws GitAPIException {
    git.add().addFilepattern(".").call();
    git.add().setUpdate(true).addFilepattern(".").call();
    git.commit().setMessage(message).setAuthor(AUTHOR).setCommitter(AUTHOR).setSign(false).call();
  }
}
