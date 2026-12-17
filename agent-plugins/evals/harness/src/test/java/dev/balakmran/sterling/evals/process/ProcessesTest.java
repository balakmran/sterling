package dev.balakmran.sterling.evals.process;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.TestRepos;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessesTest {
  @TempDir Path temp;

  private static String java() {
    return Path.of(System.getProperty("java.home"), "bin", "java").toString();
  }

  @Test
  void findsAProgramInASearchPathAndTriesWindowsExtensions() throws Exception {
    Path bin = Files.createDirectories(temp.resolve("bin"));
    Path program = bin.resolve("claude.cmd");
    TestRepos.write(program, "@echo off\n");
    program.toFile().setExecutable(true);
    String searchPath = temp.resolve("empty") + File.pathSeparator + bin;

    assertThat(Processes.find("claude", searchPath, true)).contains(program);
    assertThat(Processes.find("claude", searchPath, false)).isEmpty();
    assertThat(Processes.find("claude", null, true)).isEmpty();
  }

  @Test
  void prefersAWindowsLauncherToAnExtensionlessShimAndSkipsMalformedEntries() throws Exception {
    Path bin = Files.createDirectories(temp.resolve("npm"));
    Path shim = bin.resolve("claude");
    Path launcher = bin.resolve("claude.cmd");
    for (Path program : List.of(shim, launcher)) {
      TestRepos.write(program, "x\n");
      program.toFile().setExecutable(true);
    }
    String searchPath = "bad\0dir" + File.pathSeparator + bin;

    assertThat(Processes.find("claude", searchPath, true)).contains(launcher);
    assertThat(Processes.find("claude", searchPath, false)).contains(shim);
  }

  @Test
  void capturesBothStreamsAndTheExitCode() throws Exception {
    Path source = temp.resolve("Out.java");
    TestRepos.write(
        source,
        "public class Out { public static void main(String[] a) { System.out.print(\"o\");"
            + " System.err.print(\"e\"); System.exit(4); } }");

    Processes.Captured captured =
        Processes.capture(
            List.of(java(), source.toString()), temp, Map.of(), Duration.ofSeconds(60));

    assertThat(captured.exitCode()).isEqualTo(4);
    assertThat(captured.stdout()).isEqualTo("o");
    assertThat(captured.stderr()).isEqualTo("e");
  }

  @Test
  void stopsAProcessThatRunsTooLong() throws Exception {
    Path source = temp.resolve("Sleep.java");
    TestRepos.write(
        source,
        "public class Sleep { public static void main(String[] a) throws Exception {"
            + " Thread.sleep(60000); } }");

    int code =
        Processes.run(
            List.of(java(), source.toString()),
            temp,
            Map.of(),
            null,
            null,
            Duration.ofMillis(1500));

    assertThat(code).isEqualTo(Processes.TIMED_OUT);
  }
}
