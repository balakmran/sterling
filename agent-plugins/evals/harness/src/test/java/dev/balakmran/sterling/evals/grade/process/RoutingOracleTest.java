package dev.balakmran.sterling.evals.grade.process;

import static dev.balakmran.sterling.evals.grade.process.Transcripts.transcript;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.transcript.ClaudeTranscriptParser;
import dev.balakmran.sterling.evals.transcript.CodexTranscriptParser;
import dev.balakmran.sterling.evals.transcript.CopilotTranscriptParser;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import dev.balakmran.sterling.evals.transcript.ToolCall;
import dev.balakmran.sterling.evals.transcript.Usage;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class RoutingOracleTest {
  private static Path resource(String name) throws Exception {
    return Path.of(RoutingOracleTest.class.getResource("/transcripts/" + name).toURI());
  }

  @Test
  void readsCapturedClaudeCopilotAndCodexTranscriptsThroughOneOracle() throws Exception {
    NormalizedTranscript claude = ClaudeTranscriptParser.parse(resource("session.jsonl"), 100, 0);
    assertThat(RoutingOracle.triggered(claude)).containsExactly("adopt");

    NormalizedTranscript copilot =
        CopilotTranscriptParser.parse(resource("copilot-session.jsonl"), null, 100, 0);
    assertThat(RoutingOracle.triggered(copilot)).containsExactly("conventions");

    NormalizedTranscript codex =
        CodexTranscriptParser.parse(resource("codex-session.jsonl"), null, 100, 0);
    assertThat(RoutingOracle.triggered(codex)).containsExactly("conventions");

    for (String negative : List.of("codex-error.jsonl", "codex-refused.jsonl")) {
      assertThat(
              RoutingOracle.triggered(
                  CodexTranscriptParser.parse(resource(negative), null, 100, 0)))
          .as(negative)
          .isEmpty();
    }
    for (String negative : List.of("copilot-error.jsonl", "copilot-patch.jsonl")) {
      assertThat(
              RoutingOracle.triggered(
                  CopilotTranscriptParser.parse(resource(negative), null, 100, 0)))
          .as(negative)
          .isEmpty();
    }
  }

  @Test
  void matchesSkillToolsFileReadsShellReadsAndSkillScriptsAndIgnoresNoise() {
    NormalizedTranscript matched =
        transcript()
            .tool("Skill", "sterling:fix-cves", "")
            .tool("skill", "customize-cloud-agent", "")
            .tool("Read", "C:\\plugin\\skills\\adopt\\SKILL.md", "")
            .tool("view", "/work/plugin/skills/upgrade/SKILL.md", "")
            .shell("head -n 40 /tmp/plugin/skills/null-mark-packages/SKILL.md")
            .shell("java /plugin/skills/fix-findings/scripts/Outcomes.java stlCheck")
            .build();
    assertThat(RoutingOracle.triggered(matched))
        .containsExactly("fix-cves", "adopt", "upgrade", "null-mark-packages", "fix-findings");

    NormalizedTranscript jsonSkillFallback =
        new NormalizedTranscript(
            1,
            List.of(
                new ToolCall(
                    "Skill", null, "{\"skill\":\"sterling:conventions\"}", null, false, false, "")),
            "",
            Usage.UNKNOWN,
            10,
            0);
    assertThat(RoutingOracle.triggered(jsonSkillFallback)).containsExactly("conventions");

    NormalizedTranscript nonTriggering =
        transcript()
            .tool("Glob", "**/SKILL.md", "")
            .shell("ls /plugin/skills/adopt/SKILL.md")
            .shell("echo /plugin/skills/fix-cves/SKILL.md")
            .shell("cat /plugin/skills/adopt/scripts/Detect.java")
            .shell("java /plugin/skills/unknown-skill/scripts/Helper.java")
            .shell("cat pom.xml")
            .build();
    assertThat(RoutingOracle.triggered(nonTriggering)).isEmpty();
  }
}
