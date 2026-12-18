package dev.balakmran.sterling.evals.grade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import dev.balakmran.sterling.evals.TestRepos;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessGradleProbeTest {
  @TempDir Path temp;

  @Test
  void runsAJavaSourceFileAsAScriptWithArgumentsAndEnvironment() throws Exception {
    Path script = temp.resolve("Hello.java");
    TestRepos.write(
        script,
        """
        public class Hello {
          public static void main(String[] args) {
            System.out.println(args[0] + " " + System.getenv("EVAL_TEST"));
            System.exit(3);
          }
        }
        """);

    ProbeResult result =
        new ProcessGradleProbe().script(temp, script, List.of("hi"), Map.of("EVAL_TEST", "yes"));

    assertThat(result.stdout().strip()).isEqualTo("hi yes");
    assertThat(result.exitCode()).isEqualTo(3);
    assertThat(result.succeeded()).isFalse();
  }

  @Test
  void stlInfoKeepsTheJsonLinesOfASuccessfulBuildOnly() throws Exception {
    StubGradleProbe probe =
        new StubGradleProbe()
            .on("stlInfo --json", 0, "Starting\n{\"project\":\":\"}\n{\"project\":\":a\"}\n");

    assertThat(probe.stlInfo(temp)).containsExactly("{\"project\":\":\"}", "{\"project\":\":a\"}");
    assertThat(new StubGradleProbe().on("stlInfo --json", 1, "{\"x\":1}").stlInfo(temp)).isEmpty();
  }

  @Test
  void succeedsReadsTheExitCode() throws Exception {
    StubGradleProbe probe = new StubGradleProbe().on("stlCheck", 1, "").on("stlFmtCheck", 0, "");

    assertThat(probe.succeeds(temp, "stlCheck")).isFalse();
    assertThat(probe.succeeds(temp, "stlFmtCheck")).isTrue();
  }

  @Test
  void stopDaemonsSkipsProjectsWithoutAGradleWrapper() {
    assertThatCode(() -> new ProcessGradleProbe().stopDaemons(temp)).doesNotThrowAnyException();
  }
}
