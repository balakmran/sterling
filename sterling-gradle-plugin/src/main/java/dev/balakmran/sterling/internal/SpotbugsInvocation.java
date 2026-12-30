package dev.balakmran.sterling.internal;

import com.github.spotbugs.snom.Confidence;
import com.github.spotbugs.snom.Effort;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Pure helpers for running SpotBugs inside a reusable Gradle worker: command-line construction,
 * JVM-ergonomic heap sizing, exit-code interpretation, failure messages, and stderr scanning.
 */
final class SpotbugsInvocation {
  private static final int BUGS_FOUND_FLAG = 1;
  private static final int MISSING_CLASS_FLAG = 2;
  private static final int ANALYSIS_ERROR_FLAG = 4;
  private static final long MIN_DEFAULT_HEAP_MB = 512L;
  private static final long BYTES_PER_QUARTER_MB = 4L * 1024L * 1024L;
  private static final String FALLBACK_HEAP = "1g";

  private SpotbugsInvocation() {}

  /**
   * One required SpotBugs report option and its absolute output file path.
   *
   * @param commandLineOption the SpotBugs flag such as {@code -xml} or {@code -html}
   * @param outputPath the absolute output file path
   */
  record ReportArg(String commandLineOption, String outputPath) {}

  /**
   * Resolved inputs used to assemble SpotBugs command-line arguments.
   *
   * @param auxClassPathEntries absolute auxiliary classpath entries
   * @param useAuxclasspathFile whether to pass the auxiliary classpath through a file
   * @param auxclasspathFilePath absolute path to the auxiliary classpath file, when used
   * @param sourcePath source path string, or null when empty
   * @param showProgress whether to emit SpotBugs progress output
   * @param reports required reports
   * @param effort analysis effort, or null when unset
   * @param reportLevel confidence threshold, or null when unset
   * @param visitors explicit detectors to run
   * @param omitVisitors detectors to skip
   * @param chooseVisitors detectors to select
   * @param includeFilter absolute include filter path, or null when unset
   * @param excludeFilter absolute exclude filter path, or null when unset
   * @param baselineFile absolute baseline file path, or null when unset
   * @param onlyAnalyze package/class patterns to limit analysis
   * @param projectName project name passed to SpotBugs
   * @param release release string passed to SpotBugs
   * @param analyseClassFilePath absolute path to the file listing classes to analyze
   */
  record Options(
      List<String> auxClassPathEntries,
      boolean useAuxclasspathFile,
      @Nullable String auxclasspathFilePath,
      @Nullable String sourcePath,
      boolean showProgress,
      List<ReportArg> reports,
      @Nullable Effort effort,
      @Nullable Confidence reportLevel,
      List<String> visitors,
      List<String> omitVisitors,
      List<String> chooseVisitors,
      @Nullable String includeFilter,
      @Nullable String excludeFilter,
      @Nullable String baselineFile,
      List<String> onlyAnalyze,
      String projectName,
      String release,
      String analyseClassFilePath) {}

  /**
   * Builds SpotBugs command-line arguments matching the SpotBugs Gradle plugin's runner order.
   *
   * @param options the resolved options
   * @return the command-line arguments without {@code -exitcode}
   */
  static List<String> arguments(Options options) {
    List<String> args = new ArrayList<>();
    args.add("-timestampNow");

    if (!options.auxClassPathEntries().isEmpty()) {
      String auxFile = options.auxclasspathFilePath();
      if (options.useAuxclasspathFile() && auxFile != null) {
        args.add("-auxclasspathFromFile");
        args.add(auxFile);
      } else {
        args.add("-auxclasspath");
        args.add(String.join(File.pathSeparator, options.auxClassPathEntries()));
      }
    }

    String sourcePath = options.sourcePath();
    if (sourcePath != null && !sourcePath.isEmpty()) {
      args.add("-sourcepath");
      args.add(sourcePath);
    }

    if (options.showProgress()) {
      args.add("-progress");
    }

    for (ReportArg report : options.reports()) {
      args.add(report.commandLineOption() + "=" + report.outputPath());
    }

    Effort effort = options.effort();
    if (effort != null) {
      args.add("-effort:" + effort.name().toLowerCase(Locale.ROOT));
    }

    Confidence reportLevel = options.reportLevel();
    if (reportLevel != null) {
      String flag = confidenceFlag(reportLevel);
      if (flag != null) {
        args.add(flag);
      }
    }

    addCommaOption(args, "-visitors", options.visitors());
    addCommaOption(args, "-omitVisitors", options.omitVisitors());
    addCommaOption(args, "-chooseVisitors", options.chooseVisitors());

    String includeFilter = options.includeFilter();
    if (includeFilter != null) {
      args.add("-include");
      args.add(includeFilter);
    }
    String excludeFilter = options.excludeFilter();
    if (excludeFilter != null) {
      args.add("-exclude");
      args.add(excludeFilter);
    }
    String baselineFile = options.baselineFile();
    if (baselineFile != null) {
      args.add("-excludeBugs");
      args.add(baselineFile);
    }

    addCommaOption(args, "-onlyAnalyze", options.onlyAnalyze());

    args.add("-projectName");
    args.add(options.projectName());
    args.add("-release");
    args.add(options.release());

    args.add("-analyzeFromFile");
    args.add(options.analyseClassFilePath());

    return args;
  }

  /**
   * Chooses the worker's maximum heap size, preserving explicit {@code maxHeapSize} or {@code -Xmx}
   * flags and otherwise matching the JVM's default quarter-of-RAM ceiling.
   *
   * @param configured the task's {@code maxHeapSize}, if set
   * @param jvmArgs the task's {@code jvmArgs}
   * @param totalMemoryBytes total physical/container memory in bytes
   * @return the heap size string for Gradle's {@code setMaxHeapSize}
   */
  static String maxHeapSize(
      @Nullable String configured, List<String> jvmArgs, long totalMemoryBytes) {
    if (configured != null && !configured.isEmpty()) {
      return configured;
    }
    for (int i = jvmArgs.size() - 1; i >= 0; i--) {
      String arg = jvmArgs.get(i);
      if (isXmxFlag(arg)) {
        return arg.substring(4);
      }
    }
    if (totalMemoryBytes <= 0) {
      return FALLBACK_HEAP;
    }
    long quarterMb = Math.max(MIN_DEFAULT_HEAP_MB, totalMemoryBytes / BYTES_PER_QUARTER_MB);
    return quarterMb + "m";
  }

  /**
   * Whether the heap is limited by a flag that the {@code -Xmx} Gradle gives each worker would
   * override. {@code -Xmx} itself in {@code jvmArgs} doesn't count: {@link #maxHeapSize} keeps it.
   *
   * @param jvmArgs the task's {@code jvmArgs}
   * @param environment the variables the {@code java} command reads options from, null when unset
   * @return true when SpotBugs has to start without Gradle's {@code -Xmx}
   */
  static boolean setsHeapByFlag(List<String> jvmArgs, @Nullable String... environment) {
    return jvmArgs.stream().anyMatch(SpotbugsInvocation::isOtherHeapFlag)
        || Arrays.stream(environment)
            .filter(Objects::nonNull)
            .flatMap(options -> Arrays.stream(options.trim().split("\\s+", -1)))
            .anyMatch(option -> isXmxFlag(option) || isOtherHeapFlag(option));
  }

  // MaxRAM also matches MaxRAMPercentage and MaxRAMFraction. The last three name a file of flags.
  private static boolean isOtherHeapFlag(String arg) {
    return Stream.of("-XX:MaxHeapSize=", "-XX:MaxRAM", "-XX:Flags=", "-XX:VMOptionsFile=", "@")
        .anyMatch(arg::startsWith);
  }

  /**
   * Drops {@code -Xmx<size>} flags so Gradle's {@code setMaxHeapSize} is the single heap limit on
   * the worker command line.
   *
   * @param jvmArgs the task's {@code jvmArgs}
   * @return the arguments without {@code -Xmx<size>} flags
   */
  static List<String> jvmArgsWithoutXmx(List<String> jvmArgs) {
    return jvmArgs.stream().filter(arg -> !isXmxFlag(arg)).toList();
  }

  /**
   * Total physical (or container-limited) memory in bytes, or {@code 0} if unavailable.
   *
   * @return memory size in bytes
   */
  static long totalMemoryBytes() {
    var bean = ManagementFactory.getOperatingSystemMXBean();
    if (bean instanceof com.sun.management.OperatingSystemMXBean os) {
      return os.getTotalMemorySize();
    }
    return 0L;
  }

  /**
   * Encodes SpotBugs' counts into its bitmask exit code.
   *
   * @param bugs reported findings count
   * @param missingClasses missing classes count
   * @param errors analysis errors count
   * @return the exit code bitmask
   */
  static int exitCode(int bugs, int missingClasses, int errors) {
    return (bugs > 0 ? BUGS_FOUND_FLAG : 0)
        | (missingClasses > 0 ? MISSING_CLASS_FLAG : 0)
        | (errors > 0 ? ANALYSIS_ERROR_FLAG : 0);
  }

  /**
   * Whether an exit code represents a failure after ignoring {@code MISSING_CLASS_FLAG}, matching
   * the SpotBugs Gradle plugin.
   *
   * @param fullExitCode the exit code from {@link #exitCode}
   * @return true when bugs or analysis errors were reported
   */
  static boolean failed(int fullExitCode) {
    return (fullExitCode & ~MISSING_CLASS_FLAG) != 0;
  }

  /**
   * Formats the failure message matching the SpotBugs Gradle plugin, or returns null on success.
   *
   * @param fullExitCode the exit code from {@link #exitCode}
   * @param failedToReport whether stderr reported an HTML report generation failure
   * @param reportUris required report URIs
   * @return the error message, or null when SpotBugs succeeded
   */
  static @Nullable String failureMessage(
      int fullExitCode, boolean failedToReport, List<String> reportUris) {
    if (!failed(fullExitCode)) {
      return failedToReport ? "SpotBugs analysis succeeded but report generation failed" : null;
    }
    String base = "Verification failed: SpotBugs ended with exit code " + fullExitCode + ".";
    return reportUris.isEmpty()
        ? base
        : base + " See the report at: " + String.join(", ", reportUris);
  }

  private static boolean isXmxFlag(String arg) {
    return arg.startsWith("-Xmx") && arg.length() > 4;
  }

  private static @Nullable String confidenceFlag(Confidence confidence) {
    return switch (confidence) {
      case LOW -> "-low";
      case MEDIUM -> "-medium";
      case HIGH -> "-high";
      case DEFAULT -> null;
    };
  }

  private static void addCommaOption(List<String> args, String option, List<String> values) {
    if (!values.isEmpty()) {
      args.add(option);
      args.add(String.join(",", values));
    }
  }

  /** Tees stderr and detects the HTML report failure line SpotBugs prints without exiting. */
  static final class ErrorScanner extends FilterOutputStream {
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();
    private boolean failedToReport;

    ErrorScanner(OutputStream out) {
      super(out);
    }

    boolean failedToReport() {
      return failedToReport;
    }

    @Override
    public void write(int b) throws IOException {
      out.write(b);
      line.write(b);
      if (b == '\n') {
        checkLine();
      }
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      out.write(b, off, len);
      int start = off;
      int end = off + len;
      for (int i = off; i < end; i++) {
        if (b[i] == '\n') {
          line.write(b, start, i - start + 1);
          checkLine();
          start = i + 1;
        }
      }
      if (start < end) {
        line.write(b, start, end - start);
      }
    }

    void finish() {
      if (line.size() > 0) {
        checkLine();
      }
    }

    private void checkLine() {
      if (line.toString(StandardCharsets.UTF_8).contains("Could not generate HTML output")) {
        failedToReport = true;
      }
      line.reset();
    }
  }
}
