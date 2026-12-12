package dev.balakmran.sterling.internal;

/**
 * The entries of the guide's Troubleshooting page that Sterling's own messages link to.
 *
 * <p>Each message ends with its entry's link, on the same line so a message stays one line in the
 * console and in the findings file. The page follows the latest release, and each constant holds
 * the anchor of its entry's heading there.
 *
 * <p>Released jars keep printing these links, so an anchor never changes once it has shipped. To
 * reword an entry's heading, keep its old anchor working with a hash redirect in the site's {@code
 * docs/overrides/main.html}, as the tools page has, rather than changing the anchor here.
 */
public enum Troubleshooting {
  /** The Gradle daemon runs on a JDK below 21. */
  DAEMON_JVM("the-gradle-daemon-runs-on-a-jdk-below-21"),
  /** The project's toolchain is below Java 21. */
  TOOLCHAIN("the-toolchain-is-below-java-21"),
  /** The full SpotBugs plugin is applied beside Sterling. */
  FULL_SPOTBUGS_PLUGIN("the-full-spotbugs-plugin-is-applied"),
  /** The project's Spotless block adds google-java-format, as Sterling does. */
  SPOTLESS_STEP("spotless-already-runs-google-java-format"),
  /** The project's Spotless block adds another Java formatter beside google-java-format. */
  SECOND_FORMATTER("two-java-formatters-in-spotless"),
  /** The {@code sterling.profile} property names no profile. */
  UNKNOWN_PROFILE("an-unknown-profile"),
  /** A coverage percentage is outside 0 to 100. */
  PERCENT("a-percentage-outside-0-to-100"),
  /** A git reference setting is set but empty. */
  EMPTY_REFERENCE("an-empty-git-reference"),
  /** {@code errorsAsWarnings} and {@code warningsAsErrors} are both on. */
  BOTH_SEVERITIES("errors-as-warnings-and-warnings-as-errors-at-once"),
  /** {@code coverage.testTasks} names a task that isn't a {@code Test} task. */
  TEST_TASKS("a-test-task-that-isnt-a-test-task"),
  /** Warnings fail compilation under {@code warningsAsErrors} or {@code -Werror}. */
  WARNINGS_FAIL("warnings-fail-the-compile"),
  /** {@code stlFix} runs in the same build as a verification task. */
  FIX_WITH_GATE("stlfix-in-the-same-build-as-the-gate"),
  /** The exclude filter is in SpotBugs' own {@code spotbugs} block, which Sterling doesn't use. */
  IGNORED_FILTER("an-exclude-filter-that-is-ignored"),
  /** {@code stlBugsBaseline} runs without {@code spotbugs.baselineFile} set. */
  NO_BASELINE("stlbugsbaseline-without-a-baseline-file"),
  /** No test ran with coverage. */
  NO_TESTS("no-test-ran-with-coverage"),
  /** {@code sterlingTestedBy} names a module without Sterling's coverage data. */
  TESTED_BY("another-module-has-no-coverage-data"),
  /** {@code coverage.newCodeFrom} names a reference git can't find. */
  UNKNOWN_REFERENCE("newcodefrom-names-a-reference-git-cant-find"),
  /** {@code coverage.newCodeFrom} has no merge base, as in a shallow clone. */
  SHALLOW_CLONE("newcodefrom-in-a-shallow-clone"),
  /** {@code coverage.newCodeFrom} is set outside a git work tree. */
  NO_WORK_TREE("newcodefrom-outside-a-git-work-tree");

  /** The guide's Troubleshooting page. */
  public static final String PAGE = "https://balakmran.github.io/sterling/troubleshooting/";

  private final String anchor;

  Troubleshooting(String anchor) {
    this.anchor = anchor;
  }

  /**
   * The anchor of the entry's heading.
   *
   * @return the anchor, such as {@code an-unknown-profile}
   */
  public String anchor() {
    return anchor;
  }

  /**
   * Ends a message with a link to this entry.
   *
   * @param message the error message, ending with a full stop
   * @return the message, then {@code See} and the entry's link
   */
  public String after(String message) {
    return message + " See " + PAGE + "#" + anchor;
  }
}
