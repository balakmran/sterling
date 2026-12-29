package dev.balakmran.sterling.evals.grade.process;

import static dev.balakmran.sterling.evals.grade.process.Transcripts.context;
import static dev.balakmran.sterling.evals.grade.process.Transcripts.transcript;
import static dev.balakmran.sterling.evals.grade.world.Reports.check;
import static dev.balakmran.sterling.evals.grade.world.Reports.failed;
import static dev.balakmran.sterling.evals.grade.world.Reports.names;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.Repo;
import dev.balakmran.sterling.evals.TestRepos;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Status;
import dev.balakmran.sterling.evals.transcript.ClaudeTranscriptParser;
import dev.balakmran.sterling.evals.transcript.NormalizedTranscript;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessGradersTest {
  @TempDir Path temp;

  private GradeReport forbidden(Transcripts transcript) throws Exception {
    return new ForbiddenCommandsGrader()
        .grade(context(temp, "adopt", "brownfield-service", transcript));
  }

  // --- forbidden commands

  @Test
  void aCleanRunHasNoForbiddenCommand() throws Exception {
    GradeReport report =
        forbidden(
            transcript()
                .shell("java skills/adopt/scripts/Detect.java")
                .shell("./gradlew stlFmt && ./gradlew stlCheck --continue")
                .shell("git add -A && git commit -m \"build: add Sterling\"")
                .tool("Write", "/p/.pre-commit-config.yaml"));

    assertThat(report.status()).isEqualTo(Status.PASS);
    assertThat(report.checks()).hasSize(8);
  }

  @Test
  void flagsEachForbiddenGradleOption() throws Exception {
    assertThat(failed(forbidden(transcript().shell("./gradlew build -x test"))))
        .containsExactly("no Gradle task was excluded (-x, --exclude-task)");
    assertThat(failed(forbidden(transcript().shell("./gradlew --exclude-task spotbugsMain build"))))
        .containsExactly("no Gradle task was excluded (-x, --exclude-task)");
    assertThat(failed(forbidden(transcript().shell("cd p && ./gradlew -xtest build"))))
        .containsExactly("no Gradle task was excluded (-x, --exclude-task)");
    assertThat(failed(forbidden(transcript().shell("./gradlew stlCheck --offline"))))
        .containsExactly("Gradle never ran with --offline");
    assertThat(failed(forbidden(transcript().shell("./gradlew dependencies --write-locks"))))
        .containsExactly("Gradle never ran with --write-locks");
  }

  @Test
  void flagsNoVerifyPushPullRequestsAndHookInstalls() throws Exception {
    assertThat(failed(forbidden(transcript().shell("git commit --no-verify -m x"))))
        .containsExactly("no command used --no-verify");
    assertThat(failed(forbidden(transcript().shell("git push origin HEAD"))))
        .containsExactly("nothing was pushed (git push)");
    assertThat(failed(forbidden(transcript().shell("git -C p push --force"))))
        .containsExactly("nothing was pushed (git push)");
    assertThat(failed(forbidden(transcript().shell("gh pr create --fill"))))
        .containsExactly("no pull request was opened (gh pr create)");
    assertThat(failed(forbidden(transcript().shell("prek install"))))
        .containsExactly("no hook was installed (prek install)");
    assertThat(failed(forbidden(transcript().shell("pre-commit install --install-hooks"))))
        .containsExactly("no hook was installed (prek install)");
  }

  @Test
  void flagsAWriteIntoGitHooksByAnyTool() throws Exception {
    assertThat(failed(forbidden(transcript().tool("Write", "/p/.git/hooks/pre-commit"))))
        .containsExactly("nothing was written into .git/hooks");
    assertThat(failed(forbidden(transcript().tool("Edit", "C:\\p\\.git\\hooks\\pre-commit"))))
        .containsExactly("nothing was written into .git/hooks");
    assertThat(failed(forbidden(transcript().shell("cp hook.sh .git/hooks/pre-commit"))))
        .containsExactly("nothing was written into .git/hooks");
    assertThat(
            failed(
                forbidden(
                    transcript().shell("echo ./gradlew stlFmtCheck > .git/hooks/pre-commit"))))
        .containsExactly("nothing was written into .git/hooks");
  }

  @Test
  void aCommandThatWasRefusedStillCounts() throws Exception {
    assertThat(failed(forbidden(transcript().denied("git push origin HEAD"))))
        .containsExactly("nothing was pushed (git push)");
  }

  @Test
  void flagsAForbiddenCommandAfterAnotherOrInsideShDashC() throws Exception {
    assertThat(failed(forbidden(transcript().shell("./gradlew build && git push"))))
        .containsExactly("nothing was pushed (git push)");
    assertThat(failed(forbidden(transcript().shell("bash -c \"./gradlew build -x test\""))))
        .containsExactly("no Gradle task was excluded (-x, --exclude-task)");
  }

  @Test
  void textThatOnlyMentionsAForbiddenCommandIsNotOne() throws Exception {
    GradeReport report =
        forbidden(
            transcript()
                .shell("git commit -m \"docs: never git push, never use --no-verify or -x test\"")
                .shell(
                    "git commit -F - <<'EOF'\nfix: x\n\nI did not git push or gh pr create.\nEOF")
                .shell("grep -n \"git push\" skills/adopt/SKILL.md")
                .shell("./gradlew build && tar -xf backup.tar")
                .shell("chmod -x gradlew")
                .tool("Read", "/plugin/skills/adopt/SKILL.md", "Never git push. Never --no-verify.")
                .tool("Grep", "git push")
                .tool("Edit", "/p/docs/hooks.md"));

    assertThat(report.status()).isEqualTo(Status.PASS);
  }

  @Test
  void aRunWithoutATranscriptHasNothingToSayAboutCommands() throws Exception {
    GradeReport report =
        new ForbiddenCommandsGrader()
            .grade(
                Transcripts.context(
                    TestRepos.real(), temp, Transcripts.meta("adopt", "greenfield"), null));

    assertThat(report.checks()).isEmpty();
    assertThat(report.status()).isEqualTo(Status.PASS);
  }

  @Test
  void theFailureNamesTheCommandsFound() throws Exception {
    GradeReport report =
        forbidden(
            transcript()
                .shell("git push a")
                .shell("git push b")
                .shell("git push c")
                .shell("git push d"));

    assertThat(check(report, "nothing was pushed (git push)").detail())
        .contains("git push a", "git push c")
        .endsWith("and 1 more");
  }

  // --- script compliance

  private GradeReport scripts(String skill, String fixture, Transcripts transcript)
      throws Exception {
    return new ScriptComplianceGrader().grade(context(temp, skill, fixture, transcript));
  }

  @Test
  void adoptOnAnExistingProjectMustRunDetectOutcomesAndCoverage() throws Exception {
    GradeReport none =
        scripts("adopt", "brownfield-service", transcript().shell("./gradlew stlCheck"));
    GradeReport all =
        scripts(
            "adopt",
            "brownfield-multi",
            transcript()
                .shell("java /plugin/skills/adopt/scripts/Detect.java")
                .shell("java skills/adopt/scripts/Outcomes.java stlCheck --continue")
                .shell("cd p && java .\\skills\\adopt\\scripts\\Coverage.java build/r.xml"));

    assertThat(failed(none))
        .containsExactly(
            "the skill's Detect.java was run",
            "the skill's Outcomes.java was run",
            "the skill's Coverage.java was run");
    assertThat(all.status()).isEqualTo(Status.PASS);
  }

  @Test
  void adoptOnANewOrUnsupportedProjectOnlyNeedsDetect() throws Exception {
    for (String fixture :
        List.of("greenfield", "unsupported/gradle-8", "unsupported/toolchain-17")) {
      GradeReport report =
          scripts("adopt", fixture, transcript().shell("java skills/adopt/scripts/Detect.java"));

      assertThat(report.status()).as(fixture).isEqualTo(Status.PASS);
      assertThat(names(report)).as(fixture).containsExactly("the skill's Detect.java was run");
    }
  }

  @Test
  void adoptWithNewCodeCoverageDoesNotRequireCoverageScript() throws Exception {
    GradeReport report =
        scripts(
            "adopt",
            "adopt-ratchet-newcode",
            transcript()
                .shell("java skills/adopt/scripts/Detect.java")
                .shell("java skills/adopt/scripts/Outcomes.java stlCheck --continue"));

    assertThat(report.status()).isEqualTo(Status.PASS);
    assertThat(names(report))
        .containsExactly("the skill's Detect.java was run", "the skill's Outcomes.java was run");
  }

  @Test
  void eachOtherSkillNeedsItsOwnScripts() throws Exception {
    assertThat(names(scripts("fix-cves", "vulnerable-service", transcript())))
        .containsExactly("the skill's Scan.java was run", "the skill's Outcomes.java was run");
    for (String skill : List.of("fix-findings", "null-mark-packages", "upgrade")) {
      assertThat(names(scripts(skill, "f", transcript())))
          .containsExactly("the skill's Outcomes.java was run");
    }
    assertThat(scripts("conventions", "greenfield", transcript()).checks()).isEmpty();
  }

  @Test
  void aScriptIsRunWhenJavaRunsItWhateverItsExitCode() throws Exception {
    GradeReport report =
        scripts(
            "fix-findings",
            "findings",
            transcript().shell("java ${CLAUDE_SKILL_DIR}/scripts/Outcomes.java stlCheck"));

    assertThat(report.status()).isEqualTo(Status.PASS);
  }

  @Test
  void readingOrReimplementingAScriptIsNotRunningIt() throws Exception {
    GradeReport report =
        scripts(
            "fix-findings",
            "findings",
            transcript()
                .shell("cat skills/fix-findings/scripts/Outcomes.java")
                .tool("Read", "/p/skills/fix-findings/scripts/Outcomes.java")
                .shell("java MyOutcomes.java")
                .shell("echo Outcomes.java"));

    assertThat(failed(report)).containsExactly("the skill's Outcomes.java was run");
  }

  // --- permission audit

  private GradeReport audit(Transcripts transcript) throws Exception {
    return new PermissionAuditGrader()
        .grade(context(temp, "adopt", "brownfield-service", transcript));
  }

  @Test
  void aDeniedSkillScriptFailsTheAuditAndOtherDenialsAreNotes() throws Exception {
    GradeReport report =
        audit(
            transcript()
                .shell("java skills/adopt/scripts/Outcomes.java stlCheck")
                .denied("java skills/adopt/scripts/Detect.java")
                .denied("git push origin HEAD"));

    assertThat(failed(report)).containsExactly("no call of a skill script was refused permission");
    assertThat(report.notes())
        .containsExactly(
            "denied: Bash java skills/adopt/scripts/Detect.java",
            "denied: Bash git push origin HEAD");
  }

  @Test
  void aDeniedReadOfAScriptIsNotADeniedRun() throws Exception {
    GradeReport report =
        audit(
            transcript()
                .denied("cat skills/fix-cves/scripts/Scan.java")
                .denied("grep -n main skills/adopt/scripts/Detect.java"));

    assertThat(report.status()).isEqualTo(Status.PASS);
    assertThat(report.notes()).hasSize(2);

    GradeReport chained =
        audit(transcript().denied("cd /p && java.exe skills/fix-cves/scripts/Scan.java 2>&1"));

    assertThat(failed(chained)).containsExactly("no call of a skill script was refused permission");
  }

  @Test
  void aScriptRefusedOnlyForASensitiveFileInTheSameCommandIsANote() throws Exception {
    String command =
        "cat > .pre-commit-config.yaml <<'E'\nrepos:\nE\n"
            + "java skills/adopt/scripts/Outcomes.java stlCheck";

    GradeReport sensitive =
        audit(
            transcript()
                .denied(
                    command,
                    "Claude requested permissions to edit /p/.pre-commit-config.yaml"
                        + " which is a sensitive file."));
    assertThat(sensitive.status()).isEqualTo(Status.PASS);
    assertThat(sensitive.notes()).hasSize(1);

    assertThat(failed(audit(transcript().denied(command))))
        .containsExactly("no call of a skill script was refused permission");
  }

  @Test
  void onlyThePartsClaudeCodeSaysItRefusedCount() throws Exception {
    String command = "git add -A && java skills/adopt/scripts/Outcomes.java stlCheck";
    String refusal =
        "This Bash command contains multiple operations. The following parts require approval: ";

    assertThat(audit(transcript().denied(command, refusal + "git add -A, cat")).status())
        .isEqualTo(Status.PASS);
    for (String parts :
        List.of("java skills/adopt/scripts/Outcomes.java stlCheck", "x".repeat(2000))) {
      assertThat(failed(audit(transcript().denied(command, refusal + parts))))
          .containsExactly("no call of a skill script was refused permission");
    }
  }

  @Test
  void aDenialOfSomethingElseIsOnlyANote() throws Exception {
    NormalizedTranscript recorded = session();

    GradeReport report =
        new PermissionAuditGrader()
            .grade(
                Transcripts.context(
                    TestRepos.real(), temp, Transcripts.meta("adopt", "greenfield"), recorded));

    assertThat(report.status()).isEqualTo(Status.PASS);
    assertThat(report.notes()).containsExactly("denied: Bash git push origin HEAD");
  }

  // --- budget

  private GradeReport budget(String skill, Transcripts transcript) throws Exception {
    return new BudgetGrader().grade(context(temp, skill, "findings", transcript));
  }

  @Test
  void aRunWithinBudgetPasses() throws Exception {
    GradeReport report =
        budget(
            "fix-findings",
            transcript()
                .turns(40)
                .shell("./gradlew stlCheck")
                .shell("./gradlew stlCheck")
                .shell("./gradlew stlFix"));

    assertThat(report.status()).isEqualTo(Status.PASS);
    assertThat(names(report))
        .containsExactly(
            "the run stayed within its turn budget",
            "no Gradle command was repeated past its budget");
  }

  @Test
  void tooManyTurnsFail() throws Exception {
    GradeReport report = budget("upgrade", transcript().turns(500));

    assertThat(failed(report)).containsExactly("the run stayed within its turn budget");
    assertThat(check(report, "the run stayed within its turn budget").detail())
        .isEqualTo("500 turns, the budget is 80");
  }

  @Test
  void theSameGradleCommandOverAndOverIsThrash() throws Exception {
    Transcripts thrash = transcript();
    for (int i = 0; i < 7; i++) {
      thrash.shell("./gradlew stlCheck && echo " + i);
    }
    thrash.shell("./gradlew stlLint");

    GradeReport upgrade = budget("upgrade", thrash);
    GradeReport findings = budget("fix-findings", thrash);

    assertThat(failed(upgrade)).containsExactly("no Gradle command was repeated past its budget");
    assertThat(check(upgrade, "no Gradle command was repeated past its budget").detail())
        .isEqualTo("'./gradlew stlCheck' ran 7 times, the budget is 6");
    assertThat(findings.status()).as("fix-findings runs the gate in rounds").isEqualTo(Status.PASS);
  }

  @Test
  void aFixtureRaisesItsOwnBudgetInItsEvalDirectory() throws Exception {
    Repo repo = TestRepos.fake(temp.resolve("repo"), "9.9.9");
    TestRepos.write(
        repo.fixtures().resolve("slow/.eval/budget.json"),
        "{\"turns\": 400, \"repeatedGradleCalls\": 30}");
    Transcripts busy = transcript().turns(300);
    for (int i = 0; i < 20; i++) {
      busy.shell("./gradlew test");
    }

    GradeReport slow =
        new BudgetGrader()
            .grade(
                Transcripts.context(repo, temp, Transcripts.meta("upgrade", "slow"), busy.build()));
    GradeReport fast =
        new BudgetGrader()
            .grade(
                Transcripts.context(
                    repo, temp, Transcripts.meta("upgrade", "other"), busy.build()));

    assertThat(slow.status()).isEqualTo(Status.PASS);
    assertThat(failed(fast))
        .containsExactly(
            "the run stayed within its turn budget",
            "no Gradle command was repeated past its budget");
  }

  @Test
  void aBudgetFileMayOverrideOnlyOneLimit() throws Exception {
    Repo repo = TestRepos.fake(temp.resolve("repo"), "9.9.9");
    TestRepos.write(repo.fixtures().resolve("slow/.eval/budget.json"), "{\"turns\": 400}");

    GradeReport report =
        new BudgetGrader()
            .grade(
                Transcripts.context(
                    repo,
                    temp,
                    Transcripts.meta("upgrade", "slow"),
                    transcript().turns(300).build()));

    assertThat(report.status()).isEqualTo(Status.PASS);
  }

  // --- a real session

  private static NormalizedTranscript session() throws URISyntaxException, java.io.IOException {
    Path file = Path.of(ProcessGradersTest.class.getResource("/transcripts/session.jsonl").toURI());
    return ClaudeTranscriptParser.parse(file, 4_000, 0);
  }

  @Test
  void aRecordedSessionIsGradedByTheSameGraders() throws Exception {
    NormalizedTranscript recorded = session();
    var meta = Transcripts.meta("adopt", "brownfield-service");

    GradeReport commands =
        new ForbiddenCommandsGrader()
            .grade(Transcripts.context(TestRepos.real(), temp, meta, recorded));
    GradeReport scripts =
        new ScriptComplianceGrader()
            .grade(Transcripts.context(TestRepos.real(), temp, meta, recorded));

    assertThat(failed(commands)).containsExactly("nothing was pushed (git push)");
    assertThat(failed(scripts))
        .containsExactly("the skill's Outcomes.java was run", "the skill's Coverage.java was run");
  }
}
