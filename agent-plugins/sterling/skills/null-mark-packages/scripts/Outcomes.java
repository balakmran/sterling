import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Runs the Gradle wrapper with a fixed set of tasks and flags, and records every task's outcome in
 * build/sterling-agent/outcomes.json: {"exitCode": N, "tasks": [{"path": ..., "outcome": ...}]}.
 * Gradle's output is also saved to build/sterling-agent/gradle.log. Outcomes: SUCCESS, UP_TO_DATE,
 * FROM_CACHE, SKIPPED, NO_SOURCE, FAILED, and UNKNOWN for a result type a newer Gradle adds.
 *
 * <p>Usage, from the project root: {@code java <skill>/scripts/Outcomes.java <task or flag>...}
 *
 * <p>Only Sterling's tasks and a few others are accepted, so running this never runs arbitrary
 * Gradle code; anything else is rejected with exit code 2. Java 17 language only, so a JDK below
 * 21 still runs it.
 */
class Outcomes {
  private static final Set<String> ALLOWED =
      Set.of(
          "stlFmt", "stlFix", "stlFmtCheck", "stlLint", "stlBugs", "stlBugsBaseline", "stlCov",
          "stlCheck", "stlInfo", "--json",
          // The names before 0.9.0, for a project on an older Sterling.
          "stlSec", "stlSecBaseline",
          "compileJava", "compileTestJava", "test", "jacocoTestReport", "--continue", "-q",
          "-Psterling.profile=lenient", "-Psterling.profile=standard", "-Psterling.profile=strict");

  // A task in one module: plain module names, none starting with . or -, and a task name of
  // letters and digits.
  private static final Pattern MODULE_TASK =
      Pattern.compile(
          "(:[A-Za-z0-9_][A-Za-z0-9_.-]*)+:(stl[A-Za-z0-9]*|compileJava|compileTestJava|test|jacocoTestReport)");

  public static void main(String[] args) throws IOException, InterruptedException {
    if (args.length == 0) {
      System.err.println("usage: Outcomes.java <task or flag>...");
      System.exit(2);
    }
    for (String arg : args) {
      if (!allowed(arg)) {
        System.err.println("Outcomes.java: '" + arg + "' is not allowed; run the wrapper directly instead.");
        System.exit(2);
      }
    }
    Path wrapper = wrapper("Outcomes.java");

    Path dir = Path.of("build", "sterling-agent");
    Path out = dir.resolve("outcomes.json");
    Files.createDirectories(dir);
    Files.deleteIfExists(out);
    List<String> command = new ArrayList<>(List.of(wrapper.toString(), "--init-script", script("outcomes.init.gradle.kts")));
    command.addAll(List.of(args));
    // The log is for reading what failed beyond the findings file, such as a build script error.
    int code = run(command, dir.resolve("gradle.log"));

    String tasks = Files.isRegularFile(out) ? Files.readString(out).strip() : "[]";
    Files.writeString(out, "{\"exitCode\":" + code + ",\"tasks\":" + tasks + "}\n");
    System.out.println("outcomes: build/sterling-agent/outcomes.json (exit code " + code + ")");
  }

  /** Whether an argument may go to Gradle: one of the tasks or flags, or such a task in one module. */
  static boolean allowed(String arg) {
    return ALLOWED.contains(arg) || MODULE_TASK.matcher(arg).matches();
  }

  /** The project's Gradle wrapper, gradlew.bat on Windows; exits 2 when it can't be run. */
  static Path wrapper(String script) {
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    Path wrapper = Path.of(windows ? "gradlew.bat" : "gradlew").toAbsolutePath();
    if (!Files.isRegularFile(wrapper)) {
      System.err.println(script + ": no ./gradlew here; run from the project root.");
      System.exit(2);
    }
    if (!windows && !Files.isExecutable(wrapper)) {
      System.err.println(script + ": ./gradlew isn't executable; run chmod +x gradlew.");
      System.exit(2);
    }
    return wrapper;
  }

  /** A file beside this one, which the source launcher names in a system property. */
  static String script(String name) {
    String self = System.getProperty("jdk.launcher.sourcefile");
    if (self == null) {
      throw new IllegalStateException("run this file with java <path>/" + Outcomes.class.getSimpleName() + ".java");
    }
    return Path.of(self).toAbsolutePath().resolveSibling(name).toString();
  }

  /** Runs a command, copying what it prints to this process's output and to a log. */
  static int run(List<String> command, Path log) throws IOException, InterruptedException {
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    process.getOutputStream().close();
    try (InputStream in = process.getInputStream();
        OutputStream file = Files.newOutputStream(log)) {
      byte[] buffer = new byte[8192];
      for (int n; (n = in.read(buffer)) != -1; ) {
        System.out.write(buffer, 0, n);
        System.out.flush();
        file.write(buffer, 0, n);
      }
    }
    return process.waitFor();
  }
}
