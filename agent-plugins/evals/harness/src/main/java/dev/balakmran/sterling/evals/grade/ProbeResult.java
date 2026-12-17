package dev.balakmran.sterling.evals.grade;

/**
 * What a probe's command printed.
 *
 * @param exitCode the exit code
 * @param stdout what it wrote to standard output
 * @param stderr what it wrote to standard error
 */
public record ProbeResult(int exitCode, String stdout, String stderr) {

  /**
   * Whether the command succeeded.
   *
   * @return true for exit code 0
   */
  public boolean succeeded() {
    return exitCode == 0;
  }
}
