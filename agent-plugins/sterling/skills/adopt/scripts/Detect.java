import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Describes a Gradle project for the adopt skill, as one JSON document on standard output.
 *
 * <p>Two phases. The static phase reads files only: the Gradle and daemon JVM versions, git state,
 * hook managers, and where Sterling would go. It stops (exit 3, "supported": false) when there's no
 * wrapper, Gradle is below 9.0, or the daemon JVM is below 21, without running Gradle. The Gradle
 * phase then runs a read-only init script for each project's plugins, toolchain, dependencies and
 * sources, and stops (exit 3) when a Java project's toolchain is below 21.
 *
 * <p>Usage, from the project root: {@code java <skill>/scripts/Detect.java}
 *
 * <p>Java 17 language only, so a JDK below 21 still runs it and says so.
 */
class Detect {
  private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
  private static final Path WRAPPER_PROPS = Path.of("gradle", "wrapper", "gradle-wrapper.properties");

  // The suffix is a candidate's or a nightly's, such as -rc-1 or -20261210001234+0000.
  private static final Pattern DISTRIBUTION =
      Pattern.compile("^distributionUrl=.*gradle-([0-9][0-9.]*[0-9])(-[^/]+)?-(bin|all)\\.zip\\s*$");
  private static final Pattern STERLING_VERSION =
      Pattern.compile(
          "(dev\\.balakmran\\.sterling[^0-9]{1,40}|sterling[-_a-z]* *= *\")([0-9]+\\.[0-9]+\\.[0-9]+)");
  private static final Pattern APPLIES_JAVA = Pattern.compile("\"plugins\":\\[[^]]*\"java\"");
  private static final Pattern APPLIES_STERLING =
      Pattern.compile("\"plugins\":\\[[^]]*\"dev\\.balakmran\\.sterling\"");

  private static String staticJson = "";

  public static void main(String[] args) throws IOException, InterruptedException {
    // --- Static phase ---
    String gradleVersion =
        Files.isRegularFile(WRAPPER_PROPS) ? firstGroup(WRAPPER_PROPS, DISTRIBUTION).orElse("") : "";

    Path daemonProps = Path.of("gradle", "gradle-daemon-jvm.properties");
    String daemonJvm =
        Files.isRegularFile(daemonProps)
            ? firstGroup(daemonProps, Pattern.compile("^toolchainVersion=([0-9]+).*")).orElse("")
            : "";
    String daemonSource = "gradle-daemon-jvm.properties";
    if (daemonJvm.isEmpty()) {
      daemonJvm = javaHomeVersion();
      daemonSource = "JAVA_HOME";
    }

    boolean gitRepo = git("rev-parse", "--is-inside-work-tree").isPresent();
    boolean clean = false;
    String branch = "";
    String defaultBranch = "";
    String hookManager = "none";
    if (gitRepo) {
      clean = git("status", "--porcelain").orElse("x").isEmpty();
      branch = git("branch", "--show-current").orElse("");
      defaultBranch =
          git("symbolic-ref", "--quiet", "--short", "refs/remotes/origin/HEAD")
              .map(ref -> ref.replaceFirst("^origin/", ""))
              .orElse("");
      if (defaultBranch.isEmpty()) {
        for (String candidate : List.of("main", "master")) {
          if (git("show-ref", "--verify", "--quiet", "refs/heads/" + candidate).isPresent()) {
            defaultBranch = candidate;
            break;
          }
        }
      }
      if (isFile(".pre-commit-config.yaml")) {
        hookManager = "pre-commit";
      } else if (Files.isDirectory(Path.of(".husky"))) {
        hookManager = "husky";
      } else if (isFile("lefthook.yml") || isFile(".lefthook.yml") || isFile("lefthook.yaml")) {
        hookManager = "lefthook";
      } else if (!git("config", "--get", "core.hooksPath").orElse("").isEmpty()) {
        hookManager = "core.hooksPath";
      } else if (git("rev-parse", "--git-path", "hooks")
          .map(hooks -> Files.isRegularFile(Path.of(hooks, "pre-commit")))
          .orElse(false)) {
        hookManager = "git-hook";
      }
    }

    String buildLogic = "none";
    if (Files.isDirectory(Path.of("buildSrc"))) {
      buildLogic = "buildSrc";
    }
    if (Files.isDirectory(Path.of("build-logic"))) {
      buildLogic = "build-logic";
    }

    String sterlingVersion = sterlingVersion();
    Path wrapper = Path.of(WINDOWS ? "gradlew.bat" : "gradlew").toAbsolutePath();
    boolean hasWrapper = Files.isRegularFile(wrapper) && (WINDOWS || Files.isExecutable(wrapper));

    staticJson =
        "\"gradle\":{\"version\":%s,\"wrapper\":%s},\"daemonJvm\":{\"version\":%s,\"source\":%s},\"git\":{\"repository\":%s,\"clean\":%s,\"branch\":%s,\"defaultBranch\":%s,\"hookManager\":%s,\"blameIgnoreRevs\":%s},\"versionCatalog\":%s,\"buildLogic\":%s,\"sterlingVersion\":%s"
            .formatted(
                json(gradleVersion),
                hasWrapper,
                daemonJvm.isEmpty() ? "null" : daemonJvm,
                json(daemonSource),
                gitRepo,
                clean,
                json(branch),
                json(defaultBranch),
                json(hookManager),
                isFile(".git-blame-ignore-revs"),
                isFile("gradle/libs.versions.toml"),
                json(buildLogic),
                sterlingVersion.isEmpty() ? "null" : json(sterlingVersion));

    if (!hasWrapper || !Files.isRegularFile(WRAPPER_PROPS)) {
      stop("No Gradle wrapper. Sterling needs the build to use ./gradlew.");
    }
    if (gradleVersion.isEmpty()) {
      stop("Couldn't read the Gradle version from gradle/wrapper/gradle-wrapper.properties.");
    }
    if (major(gradleVersion) < 9) {
      stop(
          "Gradle "
              + gradleVersion
              + ": Sterling needs Gradle 9.0 or later. Upgrade the wrapper first.");
    }
    if (daemonJvm.isEmpty()) {
      stop("Couldn't find the JDK Gradle runs on.");
    }
    if (Integer.parseInt(daemonJvm) < 21) {
      stop(
          "Gradle runs on JDK "
              + daemonJvm
              + " ("
              + daemonSource
              + "): Sterling needs JDK 21 or later for the Gradle daemon.");
    }

    // --- Gradle phase ---
    Process process =
        new ProcessBuilder(
                wrapper.toString(),
                "-q",
                "--no-configuration-cache",
                "--init-script",
                sibling("detect.init.gradle.kts"),
                "sterlingDetect")
            .redirectErrorStream(true)
            .start();
    process.getOutputStream().close();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (process.waitFor() != 0) {
      List<String> lines = output.lines().toList();
      stop(
          "The build failed while detecting: "
              + String.join("\n", lines.subList(Math.max(0, lines.size() - 20), lines.size())));
    }
    List<String> projects =
        output
            .lines()
            .filter(line -> line.startsWith("STERLING_DETECT "))
            .map(line -> line.substring("STERLING_DETECT ".length()))
            .toList();

    // A Java project without a toolchain compiles with the daemon's JDK.
    StringBuilder below = new StringBuilder();
    for (String project : projects) {
      if (!APPLIES_JAVA.matcher(project).find()) {
        continue;
      }
      Matcher path = Pattern.compile("^\\{\"path\":\"([^\"]*)\"").matcher(project);
      String toolchain = lastGroup(project, Pattern.compile("\"toolchain\":([0-9]+|null)"));
      if (toolchain.isEmpty() || toolchain.equals("null")) {
        toolchain = daemonJvm;
      }
      if (Integer.parseInt(toolchain) < 21) {
        below.append(' ').append(path.find() ? path.group(1) : "").append(" (").append(toolchain).append(')');
      }
    }

    // A version declared but applied by no project, such as a catalog entry added ahead: not
    // adopted.
    String joined = String.join(",", projects);
    if (!sterlingVersion.isEmpty() && !APPLIES_STERLING.matcher(joined).find()) {
      staticJson =
          staticJson.replace(
              "\"sterlingVersion\":" + json(sterlingVersion), "\"sterlingVersion\":null");
    }

    staticJson += ",\"projects\":[" + joined + "]";
    if (below.length() > 0) {
      stop("Java toolchain below 21 in:" + below + ". Sterling needs Java 21 or later.");
    }

    System.out.println("{\"supported\":true,\"stopReason\":null," + staticJson + "}");
  }

  private static void stop(String reason) {
    System.out.println("{\"supported\":false,\"stopReason\":" + json(reason) + "," + staticJson + "}");
    System.exit(3);
  }

  /** A JSON string: every control character escaped, as Gradle's output can hold any. */
  private static String json(String s) {
    StringBuilder out = new StringBuilder("\"");
    for (char c : s.toCharArray()) {
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '"' -> out.append("\\\"");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20) {
            out.append(String.format("\\u%04x", (int) c));
          } else {
            out.append(c);
          }
        }
      }
    }
    return out.append('"').toString();
  }

  private static int major(String version) {
    return Integer.parseInt(version.replaceFirst("^([0-9]+).*", "$1"));
  }

  private static boolean isFile(String path) {
    return Files.isRegularFile(Path.of(path));
  }

  /** The first line of a file that matches, its first group. */
  private static Optional<String> firstGroup(Path file, Pattern pattern) throws IOException {
    for (String line : Files.readAllLines(file, StandardCharsets.ISO_8859_1)) {
      Matcher matcher = pattern.matcher(line);
      if (matcher.matches()) {
        return Optional.of(matcher.group(1));
      }
    }
    return Optional.empty();
  }

  private static String lastGroup(String text, Pattern pattern) {
    Matcher matcher = pattern.matcher(text);
    String last = "";
    while (matcher.find()) {
      last = matcher.group(1);
    }
    return last;
  }

  /** The major version of the JDK at JAVA_HOME, or of the one running this. */
  private static String javaHomeVersion() throws InterruptedException {
    String home = System.getenv("JAVA_HOME");
    if (home == null || home.isEmpty()) {
      return String.valueOf(Runtime.version().feature());
    }
    Path java = Path.of(home, "bin", WINDOWS ? "java.exe" : "java");
    try {
      Process process = new ProcessBuilder(java.toString(), "-version").redirectErrorStream(true).start();
      process.getOutputStream().close();
      String first =
          new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
              .lines()
              .findFirst()
              .orElse("");
      process.waitFor();
      // JDK 8 and older say "1.8.0_..."
      Matcher version = Pattern.compile("version \"(?:1\\.)?([0-9]+)").matcher(first);
      return version.find() ? version.group(1) : "";
    } catch (IOException e) {
      return "";
    }
  }

  /** A git command's output, trimmed, or empty when it fails. */
  private static Optional<String> git(String... args) throws InterruptedException {
    List<String> command = new ArrayList<>(List.of("git"));
    command.addAll(Arrays.asList(args));
    try {
      Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
      process.getOutputStream().close();
      String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      return process.waitFor() == 0 ? Optional.of(output.strip()) : Optional.empty();
    } catch (IOException e) {
      // No git installed: not a repository, as far as this can tell.
      return Optional.empty();
    }
  }

  /** The first Sterling version a build file or the catalog names, in path order. */
  private static String sterlingVersion() throws IOException {
    Set<String> skipped = Set.of("build", "out", "target", "node_modules");
    List<Path> builds = new ArrayList<>();
    Path root = Path.of(".");
    Files.walkFileTree(
        root,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
            String name = String.valueOf(directory.getFileName());
            boolean skip = !directory.equals(root) && (name.startsWith(".") || skipped.contains(name));
            return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            String name = file.getFileName().toString();
            if (name.endsWith(".gradle.kts") || name.endsWith(".gradle") || name.equals("libs.versions.toml")) {
              builds.add(file);
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path file, IOException e) {
            // A directory this user can't read has no build file of theirs.
            return FileVisitResult.CONTINUE;
          }
        });
    builds.sort(null);
    for (Path file : builds) {
      List<String> lines;
      try {
        lines = Files.readAllLines(file, StandardCharsets.ISO_8859_1);
      } catch (IOException e) {
        continue;
      }
      for (String line : lines) {
        Matcher matcher = STERLING_VERSION.matcher(line);
        if (matcher.find()) {
          return matcher.group(2);
        }
      }
    }
    return "";
  }

  /** A file beside this one, which the source launcher names in a system property. */
  private static String sibling(String name) {
    String self = System.getProperty("jdk.launcher.sourcefile");
    if (self == null) {
      throw new IllegalStateException("run this file with java <path>/Detect.java");
    }
    return Path.of(self).toAbsolutePath().resolveSibling(name).toString();
  }
}
