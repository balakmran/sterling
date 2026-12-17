package dev.balakmran.sterling.evals.agent;

import java.nio.file.Path;

/**
 * How an agent's run ended.
 *
 * @param exitCode the agent process's exit code
 * @param wallTimeMs how long it ran, in milliseconds
 * @param stdout the file holding what it printed to standard output, its raw transcript
 * @param stderr the file holding what it printed to standard error
 */
public record AgentResult(int exitCode, long wallTimeMs, Path stdout, Path stderr) {}
