package dev.balakmran.sterling.internal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

/**
 * Coverage of the lines that changed, read from a JaCoCo XML report.
 *
 * <p>JaCoCo's report lists each source file's lines with their missed and covered instructions and
 * branches. A changed line counts when it has any: comments, imports and blank lines carry none.
 */
final class NewCodeCoverage {
  /**
   * A changed line with code the tests didn't fully run.
   *
   * @param path the line's file, as the repository names it
   * @param line the 1-based line number
   * @param missedInstructions the instructions no test ran
   * @param missedBranches the branches no test took
   * @param branches the line's branches, taken or not
   */
  record Uncovered(
      String path, int line, long missedInstructions, long missedBranches, long branches) {}

  /**
   * What the changed lines cover.
   *
   * @param coveredInstructions the changed lines' instructions the tests ran
   * @param totalInstructions the changed lines' instructions
   * @param coveredBranches the changed lines' branches the tests took
   * @param totalBranches the changed lines' branches
   * @param uncovered the changed lines with a missed instruction or branch, by path then line
   */
  record Result(
      long coveredInstructions,
      long totalInstructions,
      long coveredBranches,
      long totalBranches,
      List<Uncovered> uncovered) {
    /**
     * Whether no changed line has any code to measure.
     *
     * @return true when there are no instructions and no branches
     */
    boolean nothingToMeasure() {
      return totalInstructions == 0 && totalBranches == 0;
    }

    /**
     * The share of instructions covered, rounded down so a value just under a threshold never
     * prints as equal to it.
     *
     * @return the percentage, or null when there are no instructions
     */
    @Nullable BigDecimal instructionPercent() {
      return percent(coveredInstructions, totalInstructions);
    }

    /**
     * The share of branches covered, rounded down.
     *
     * @return the percentage, or null when there are no branches
     */
    @Nullable BigDecimal branchPercent() {
      return percent(coveredBranches, totalBranches);
    }

    /**
     * Whether instruction coverage is below a minimum. No instructions is never below.
     *
     * @param minimum the minimum, in percent
     * @return true when below
     */
    boolean instructionBelow(int minimum) {
      return below(instructionPercent(), minimum);
    }

    /**
     * Whether branch coverage is below a minimum. No branches is never below.
     *
     * @param minimum the minimum, in percent
     * @return true when below
     */
    boolean branchBelow(int minimum) {
      return below(branchPercent(), minimum);
    }

    private static boolean below(@Nullable BigDecimal percent, int minimum) {
      return percent != null && percent.compareTo(BigDecimal.valueOf(minimum)) < 0;
    }

    /**
     * A share as a percentage, rounded down to one decimal place.
     *
     * @param covered the units covered
     * @param total all the units
     * @return the percentage, or null when there are no units
     */
    static @Nullable BigDecimal percent(long covered, long total) {
      return total == 0
          ? null
          // In BigDecimal before multiplying: covered * 100 can overflow a long.
          : BigDecimal.valueOf(covered)
              .multiply(BigDecimal.valueOf(100))
              .divide(BigDecimal.valueOf(total), 1, RoundingMode.FLOOR);
    }
  }

  private NewCodeCoverage() {}

  /**
   * Sums coverage over the changed lines of a report.
   *
   * @param report the report's {@code <report>} element
   * @param changed each changed file's changed line numbers, by repository path
   * @param repositoryPath turns a package-relative source path, such as {@code
   *     com/example/Foo.java}, into the repository path, or null when the file isn't found
   * @return the totals and the changed lines that aren't fully covered
   */
  static Result measure(
      Element report,
      Map<String, SortedSet<Integer>> changed,
      Function<String, @Nullable String> repositoryPath) {
    long coveredInstructions = 0;
    long totalInstructions = 0;
    long coveredBranches = 0;
    long totalBranches = 0;
    List<Uncovered> uncovered = new ArrayList<>();
    for (Element pkg : Xml.children(report, "package")) {
      String prefix = pkg.getAttribute("name").isEmpty() ? "" : pkg.getAttribute("name") + "/";
      for (Element source : Xml.children(pkg, "sourcefile")) {
        String path = repositoryPath.apply(prefix + source.getAttribute("name"));
        SortedSet<Integer> lines = path == null ? null : changed.get(path);
        if (path == null || lines == null) {
          continue;
        }
        for (Element line : Xml.children(source, "line")) {
          int number = Integer.parseInt(line.getAttribute("nr"));
          if (!lines.contains(number)) {
            continue;
          }
          long missedInstructions = Long.parseLong(line.getAttribute("mi"));
          long coveredHere = Long.parseLong(line.getAttribute("ci"));
          long missedBranches = Long.parseLong(line.getAttribute("mb"));
          long coveredBranchesHere = Long.parseLong(line.getAttribute("cb"));
          totalInstructions += missedInstructions + coveredHere;
          coveredInstructions += coveredHere;
          totalBranches += missedBranches + coveredBranchesHere;
          coveredBranches += coveredBranchesHere;
          if (missedInstructions > 0 || missedBranches > 0) {
            uncovered.add(
                new Uncovered(
                    path,
                    number,
                    missedInstructions,
                    missedBranches,
                    missedBranches + coveredBranchesHere));
          }
        }
      }
    }
    uncovered.sort(
        java.util.Comparator.comparing(Uncovered::path).thenComparingInt(Uncovered::line));
    return new Result(
        coveredInstructions, totalInstructions, coveredBranches, totalBranches, uncovered);
  }
}
