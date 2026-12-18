package dev.balakmran.sterling.evals.grade.process;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.Skills;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Determines which Sterling skills were triggered in a normalized transcript using one cross-agent
 * oracle across Claude Code, GitHub Copilot CLI, and Codex CLI.
 *
 * <p>A Sterling skill counts as triggered when any of these holds:
 *
 * <ul>
 *   <li>a {@code Skill} / {@code skill} tool call names it (with or without a {@code sterling:}
 *       namespace prefix);
 *   <li>a file-reading tool or shell read command reads {@code .../skills/<name>/SKILL.md}; or
 *   <li>a shell {@code java} command runs a skill script matching {@code
 *       .../<name>/scripts/<Script>.java}.
 * </ul>
 */
public final class RoutingOracle {
  private static final Set<String> SKILL_SET = Set.copyOf(Skills.ALL);
  private static final String STERLING_PREFIX = "sterling:";
  private static final Set<String> FILE_READ_TOOLS =
      Set.of("read", "view", "read_file", "open_file");
  // Shell utilities that only inspect metadata, manipulate files, or print strings rather than
  // reading content.
  private static final Set<String> NON_READ_SHELL_PROGRAMS =
      Set.of(
          "ls",
          "stat",
          "file",
          "echo",
          "printf",
          "test",
          "[",
          "dirname",
          "basename",
          "realpath",
          "readlink",
          "wc",
          "rm",
          "mv",
          "cp",
          "chmod",
          "touch");
  private static final Pattern SKILL_MD_PATH =
      Pattern.compile("(?i)(?:^|[/\\\\])skills[/\\\\]([a-z-]+)[/\\\\]SKILL\\.md$");
  private static final Pattern SCRIPT_PATH =
      Pattern.compile("(?:^|[/\\\\])([a-z-]+)[/\\\\]scripts[/\\\\][A-Za-z][A-Za-z0-9]*\\.java$");

  private RoutingOracle() {}

  /**
   * Returns the ordered set of Sterling skill names triggered in {@code transcript}.
   *
   * @param transcript the normalized transcript to inspect
   * @return an unmodifiable insertion-ordered set of triggered skill names from {@link Skills#ALL}
   */
  public static Set<String> triggered(NormalizedTranscript transcript) {
    Set<String> found = new LinkedHashSet<>();
    for (ToolCall call : transcript.toolCalls()) {
      String tool = call.tool().toLowerCase(Locale.ROOT);
      if (tool.equals("skill")) {
        addIfSkill(skillName(call), found);
        continue;
      }
      if (FILE_READ_TOOLS.contains(tool)) {
        addMatchedSkill(SKILL_MD_PATH, call.command(), found);
        continue;
      }
      @Nullable String command = call.command();
      if (call.isShell() && command != null) {
        inspectShell(command, found);
      }
    }
    return Collections.unmodifiableSet(found);
  }

  private static @Nullable String skillName(ToolCall call) {
    @Nullable String direct = call.command();
    if (direct != null && !direct.isBlank()) {
      return direct;
    }
    try {
      JsonNode node = Json.tree(call.input()).path("skill");
      return node.isString() ? node.asString() : null;
    } catch (IOException ignored) {
      return null;
    }
  }

  private static void inspectShell(String command, Set<String> found) {
    for (Shell.Simple simple : Shell.simple(command)) {
      String program = simple.program().toLowerCase(Locale.ROOT);
      if (!NON_READ_SHELL_PROGRAMS.contains(program)) {
        for (String word : simple.words()) {
          addMatchedSkill(SKILL_MD_PATH, word, found);
        }
      }
      if (program.equals("java")) {
        for (String word : simple.words()) {
          addMatchedSkill(SCRIPT_PATH, word, found);
        }
      }
    }
  }

  private static void addMatchedSkill(Pattern pattern, @Nullable String text, Set<String> found) {
    if (text == null || text.isEmpty()) {
      return;
    }
    Matcher matcher = pattern.matcher(text.strip());
    if (matcher.find()) {
      addIfSkill(matcher.group(1), found);
    }
  }

  private static void addIfSkill(@Nullable String raw, Set<String> found) {
    if (raw == null) {
      return;
    }
    String normalized = raw.strip().toLowerCase(Locale.ROOT);
    if (normalized.startsWith(STERLING_PREFIX)) {
      normalized = normalized.substring(STERLING_PREFIX.length());
    }
    if (SKILL_SET.contains(normalized)) {
      found.add(normalized);
    }
  }
}
