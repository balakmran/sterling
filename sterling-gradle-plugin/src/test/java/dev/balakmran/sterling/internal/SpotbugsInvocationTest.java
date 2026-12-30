package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.spotbugs.snom.Confidence;
import com.github.spotbugs.snom.Effort;
import dev.balakmran.sterling.internal.SpotbugsInvocation.ErrorScanner;
import dev.balakmran.sterling.internal.SpotbugsInvocation.Options;
import dev.balakmran.sterling.internal.SpotbugsInvocation.ReportArg;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpotbugsInvocationTest {
  @Test
  void buildsMinimalArgumentsWithoutOptionalFlags() {
    Options options =
        new Options(
            List.of(),
            false,
            null,
            null,
            false,
            List.of(),
            null,
            null,
            List.of(),
            List.of(),
            List.of(),
            null,
            null,
            null,
            List.of(),
            "app",
            "1.0",
            "/abs/classes.txt");

    assertThat(SpotbugsInvocation.arguments(options))
        .containsExactly(
            "-timestampNow",
            "-projectName",
            "app",
            "-release",
            "1.0",
            "-analyzeFromFile",
            "/abs/classes.txt");
  }

  @Test
  void buildsFullArgumentsWithAuxFileAndEveryFilterAndVisitorOption() {
    Options options =
        new Options(
            List.of("/a.jar", "/b.jar"),
            true,
            "/abs/aux.txt",
            "/abs/src",
            true,
            List.of(
                new ReportArg("-xml", "/abs/main.xml"),
                new ReportArg("-html:/abs/s.xsl", "/abs/main.html")),
            Effort.MAX,
            Confidence.LOW,
            List.of("V1", "V2"),
            List.of("O1"),
            List.of("C1"),
            "/abs/include.xml",
            "/abs/exclude.xml",
            "/abs/baseline.xml",
            List.of("com.example.-"),
            "svc",
            "2.0",
            "/abs/classes.txt");

    assertThat(SpotbugsInvocation.arguments(options))
        .containsExactly(
            "-timestampNow",
            "-auxclasspathFromFile",
            "/abs/aux.txt",
            "-sourcepath",
            "/abs/src",
            "-progress",
            "-xml=/abs/main.xml",
            "-html:/abs/s.xsl=/abs/main.html",
            "-effort:max",
            "-low",
            "-visitors",
            "V1,V2",
            "-omitVisitors",
            "O1",
            "-chooseVisitors",
            "C1",
            "-include",
            "/abs/include.xml",
            "-exclude",
            "/abs/exclude.xml",
            "-excludeBugs",
            "/abs/baseline.xml",
            "-onlyAnalyze",
            "com.example.-",
            "-projectName",
            "svc",
            "-release",
            "2.0",
            "-analyzeFromFile",
            "/abs/classes.txt");
  }

  @Test
  void buildsInlineAuxClasspathAndAllConfidenceLevels() {
    for (var entry :
        List.of(
            new Object[] {Confidence.MEDIUM, "-medium"},
            new Object[] {Confidence.HIGH, "-high"},
            new Object[] {Confidence.DEFAULT, null})) {
      Options options =
          new Options(
              List.of("/a.jar", "/b.jar"),
              false,
              null,
              "",
              false,
              List.of(),
              Effort.DEFAULT,
              (Confidence) entry[0],
              List.of(),
              List.of(),
              List.of(),
              null,
              null,
              null,
              List.of(),
              "svc",
              "1.0",
              "/abs/classes.txt");

      List<String> args = SpotbugsInvocation.arguments(options);
      assertThat(args)
          .containsSubsequence("-auxclasspath", "/a.jar" + File.pathSeparator + "/b.jar");
      assertThat(args).doesNotContain("-sourcepath");
      if (entry[1] != null) {
        assertThat(args).contains((String) entry[1]);
      } else {
        assertThat(args).doesNotContain("-low", "-medium", "-high");
      }
    }
  }

  @Test
  void picksConfiguredHeapThenLastXmxThenQuarterOfRam() {
    long fortyEightGb = 48L * 1024 * 1024 * 1024;
    long fiveTwelveMb = 512L * 1024 * 1024;

    assertThat(SpotbugsInvocation.maxHeapSize("2g", List.of("-Xmx768m"), fortyEightGb))
        .isEqualTo("2g");
    assertThat(
            SpotbugsInvocation.maxHeapSize(
                "", List.of("-Xmx512m", "-Xmx", "-Xmx768m"), fortyEightGb))
        .isEqualTo("768m");
    assertThat(SpotbugsInvocation.maxHeapSize(null, List.of("-Dfoo=bar"), fortyEightGb))
        .isEqualTo("12288m");
    assertThat(SpotbugsInvocation.maxHeapSize(null, List.of(), fiveTwelveMb)).isEqualTo("512m");
    assertThat(SpotbugsInvocation.maxHeapSize(null, List.of(), 0L)).isEqualTo("1g");
    assertThat(SpotbugsInvocation.totalMemoryBytes()).isPositive();
  }

  @Test
  void onlyAHeapFlagGradleWouldOverrideNeedsSpotbugsOwnRunner() {
    assertThat(
            SpotbugsInvocation.setsHeapByFlag(
                List.of("-Xmx2g", "-XX:CICompilerCount=3"), null, null))
        .isFalse();
    assertThat(SpotbugsInvocation.setsHeapByFlag(List.of(), "", "-Dkey=value -Xss2m")).isFalse();

    for (String flag :
        List.of(
            "-XX:MaxHeapSize=3g",
            "-XX:MaxRAM=8g",
            "-XX:MaxRAMPercentage=50",
            "-XX:Flags=jvm.flags",
            "-XX:VMOptionsFile=jvm.options",
            "@jvm.args")) {
      assertThat(SpotbugsInvocation.setsHeapByFlag(List.of(flag))).as(flag).isTrue();
      assertThat(SpotbugsInvocation.setsHeapByFlag(List.of(), null, "-Da=b  " + flag))
          .as(flag)
          .isTrue();
    }
    assertThat(SpotbugsInvocation.setsHeapByFlag(List.of(), "-Xmx2g")).isTrue();
  }

  @Test
  void stripsOnlySizedXmxFlags() {
    assertThat(
            SpotbugsInvocation.jvmArgsWithoutXmx(
                List.of("-Djava.awt.headless=true", "-Xmx768m", "-Xmx", "-XX:CICompilerCount=3")))
        .containsExactly("-Djava.awt.headless=true", "-Xmx", "-XX:CICompilerCount=3");
  }

  @Test
  void matchesSpotbugsExitCodesAndFailureMessages() {
    assertThat(SpotbugsInvocation.exitCode(0, 0, 0)).isEqualTo(0);
    assertThat(SpotbugsInvocation.exitCode(1, 0, 0)).isEqualTo(1);
    assertThat(SpotbugsInvocation.exitCode(0, 2, 0)).isEqualTo(2);
    assertThat(SpotbugsInvocation.exitCode(1, 1, 0)).isEqualTo(3);
    assertThat(SpotbugsInvocation.exitCode(0, 0, 1)).isEqualTo(4);
    assertThat(SpotbugsInvocation.exitCode(1, 1, 1)).isEqualTo(7);

    assertThat(SpotbugsInvocation.failed(0)).isFalse();
    assertThat(SpotbugsInvocation.failed(2)).isFalse();
    assertThat(SpotbugsInvocation.failed(1)).isTrue();
    assertThat(SpotbugsInvocation.failed(3)).isTrue();
    assertThat(SpotbugsInvocation.failed(4)).isTrue();

    assertThat(SpotbugsInvocation.failureMessage(0, false, List.of())).isNull();
    assertThat(SpotbugsInvocation.failureMessage(2, false, List.of())).isNull();
    assertThat(SpotbugsInvocation.failureMessage(0, true, List.of()))
        .isEqualTo("SpotBugs analysis succeeded but report generation failed");
    assertThat(SpotbugsInvocation.failureMessage(2, true, List.of()))
        .isEqualTo("SpotBugs analysis succeeded but report generation failed");
    assertThat(SpotbugsInvocation.failureMessage(1, false, List.of()))
        .isEqualTo("Verification failed: SpotBugs ended with exit code 1.");
    assertThat(
            SpotbugsInvocation.failureMessage(3, false, List.of("file:///a.xml", "file:///b.html")))
        .isEqualTo(
            "Verification failed: SpotBugs ended with exit code 3. See the report at:"
                + " file:///a.xml, file:///b.html");
  }

  @Test
  void errorScannerTeesStderrAndDetectsHtmlFailureAcrossChunksAndTrailingLines()
      throws IOException {
    ByteArrayOutputStream sink = new ByteArrayOutputStream();
    ErrorScanner scanner = new ErrorScanner(sink);
    scanner.write("ok\n".getBytes(StandardCharsets.UTF_8));
    scanner.write('x');
    scanner.write('\n');
    scanner.finish();
    assertThat(scanner.failedToReport()).isFalse();
    assertThat(sink.toString(StandardCharsets.UTF_8)).isEqualTo("ok\nx\n");

    ByteArrayOutputStream splitSink = new ByteArrayOutputStream();
    ErrorScanner splitScanner = new ErrorScanner(splitSink);
    splitScanner.write("prefix Could not generate ".getBytes(StandardCharsets.UTF_8));
    splitScanner.write("HTML output: bad xsl".getBytes(StandardCharsets.UTF_8));
    assertThat(splitScanner.failedToReport()).isFalse();
    splitScanner.finish();
    assertThat(splitScanner.failedToReport()).isTrue();
    assertThat(splitSink.toString(StandardCharsets.UTF_8))
        .isEqualTo("prefix Could not generate HTML output: bad xsl");
  }
}
