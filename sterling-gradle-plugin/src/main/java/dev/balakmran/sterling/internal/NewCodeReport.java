package dev.balakmran.sterling.internal;

import java.util.ArrayList;
import java.util.List;

/** What the tasks that gate findings on new code print, in the same words for each tool. */
final class NewCodeReport {
  /** The most findings printed. */
  static final int LIMIT = 50;

  private NewCodeReport() {}

  /**
   * The findings' lines, cut after {@value #LIMIT}.
   *
   * @param findings one line per finding
   * @param findingsFile the findings file's path, as printed
   * @return the lines, then one about the rest if any
   */
  static List<String> lines(List<String> findings, String findingsFile) {
    if (findings.size() <= LIMIT) {
      return findings;
    }
    List<String> lines = new ArrayList<>(findings.subList(0, LIMIT));
    lines.add("... and " + (findings.size() - LIMIT) + " more: " + findingsFile);
    return lines;
  }

  /**
   * The line that sums a run up, whether it passes or not.
   *
   * @param ref the git reference
   * @param mergeBase the merge base's commit ID
   * @param count how many findings are on new code
   * @param elsewhere how many others would fail without the reference
   * @param findingsFile the findings file's path, as printed
   * @return the line, such as {@code New code since origin/main (merge base 1a2b3c4): 2 findings}
   */
  static String summary(
      String ref, String mergeBase, int count, int elsewhere, String findingsFile) {
    return "New code since "
        + ref
        + " (merge base "
        + mergeBase.substring(0, 7)
        + "): "
        + (count == 0 ? "no findings" : findings(count))
        + (elsewhere == 0 ? "" : ". " + elsewhere + " elsewhere, in " + findingsFile);
  }

  /**
   * Why the task fails.
   *
   * @param ref the git reference
   * @param count how many findings are on new code
   * @return the message
   */
  static String failure(String ref, int count) {
    return findings(count)
        + " on code changed since "
        + ref
        + (count == 1 ? " fails the gate. It is" : " fail the gate. They are")
        + " listed above.";
  }

  private static String findings(int count) {
    return count + (count == 1 ? " finding" : " findings");
  }
}
