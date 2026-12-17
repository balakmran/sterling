package dev.balakmran.sterling.evals.agent;

import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.io.IOException;
import org.jspecify.annotations.Nullable;

/**
 * One coding agent's command line, as the harness drives it.
 *
 * <p>An adapter starts the agent headless on a prepared project with the agent plugin loaded, keeps
 * the raw output in files, and reads that output into a {@link NormalizedTranscript}. It isolates
 * any state its agent keeps, in the run's work directory and never by changing {@code HOME}, which
 * Gradle, the JDK and git all need.
 */
public interface AgentAdapter {

  /**
   * The agent's name as the command line gives it.
   *
   * @return such as {@code claude}
   */
  String name();

  /**
   * Whether this adapter runs the agent itself. One that doesn't only tells a person or another
   * harness how to play the agent, and there is nothing to parse afterwards.
   *
   * @return true when {@link #run} starts the agent
   */
  boolean headless();

  /**
   * The model a run asks for when the user names none, for an agent whose own default isn't one to
   * compare runs by.
   *
   * @return the model, or null to leave the choice to the agent
   */
  default @Nullable String defaultModel() {
    return null;
  }

  /**
   * Runs the agent on the project and waits for it to end.
   *
   * @param context the project, plugin and prompt
   * @return how the run ended, and where its raw output is
   * @throws IOException if the agent can't be started
   * @throws InterruptedException if this thread is interrupted while waiting
   */
  AgentResult run(RunContext context) throws IOException, InterruptedException;

  /**
   * Reads a finished run's raw output.
   *
   * @param result the run's result, whose files hold the raw output
   * @return what the agent did, in the common shape
   * @throws IOException if the output can't be read
   */
  NormalizedTranscript parse(AgentResult result) throws IOException;
}
