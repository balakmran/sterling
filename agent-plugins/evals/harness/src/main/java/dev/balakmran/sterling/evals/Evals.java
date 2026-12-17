package dev.balakmran.sterling.evals;

import dev.balakmran.sterling.evals.grade.GraderRegistry;
import dev.balakmran.sterling.evals.grade.ProcessGradleProbe;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;

/**
 * The eval harness's command line: {@code run}, {@code verify} and {@code compare}, run with {@code
 * ./gradlew :eval-harness:run --args="run claude adopt brownfield-service"} or from the installed
 * distribution.
 */
public final class Evals {
  private Evals() {}

  /**
   * Runs a command and exits with its code.
   *
   * @param args the command line
   * @throws InterruptedException if the thread is interrupted while a child process runs
   */
  public static void main(String[] args) throws InterruptedException {
    // JGit logs through SLF4J, and nothing here reads its logs; this keeps the missing-provider
    // warning off the console.
    System.setProperty("slf4j.provider", "org.slf4j.helpers.NOP_FallbackServiceProvider");
    System.setProperty("slf4j.internal.verbosity", "ERROR");
    System.exit(execute(List.of(args), System.out, System.err, Path.of("")));
  }

  /**
   * Runs a command line.
   *
   * @param args the arguments after the program's name
   * @param out where progress and results go
   * @param err where errors go
   * @param workingDirectory where to start looking for the Sterling checkout
   * @return the exit code: 0 pass, 1 fail, 2 usage, 3 environment blocked
   * @throws InterruptedException if the thread is interrupted while a child process runs
   */
  public static int execute(
      List<String> args, PrintStream out, PrintStream err, Path workingDirectory)
      throws InterruptedException {
    Command command;
    try {
      command = Cli.parse(args);
    } catch (UsageException e) {
      err.println("evals: " + e.getMessage());
      err.print(Cli.USAGE);
      return Runner.USAGE;
    }
    return new Runner(
            out, err, workingDirectory, GraderRegistry.standard(), new ProcessGradleProbe())
        .execute(command);
  }
}
