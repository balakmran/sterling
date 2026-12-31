---
name: fix-findings
description: >-
  Fix what Sterling's code-quality gate (dev.balakmran.sterling) reports: Error
  Prone and NullAway compile errors, SpotBugs findings, coverage below the
  threshold and formatting, in rounds, with one commit per tool. Use when
  stlCheck, stlLint, stlBugs (stlSec before 0.9.0), stlCov or stlFmtCheck
  failed, or when asked to fix the Sterling, Error Prone, NullAway, SpotBugs or
  coverage findings. Applies Error Prone's automatic fixes first, then fixes
  code and writes tests; suppresses only as a last resort, with a reason.
license: Apache-2.0
allowed-tools: Bash(java ${CLAUDE_SKILL_DIR}/scripts/Outcomes.java:*)
metadata:
  sterling-version: "0.14.0" # x-release-please-version
---

# Fix Sterling's findings

Sterling's gate is `stlCheck`: formatting, Error Prone and NullAway,
SpotBugs and coverage. This skill makes it pass by fixing the code, not the
gate. Per-tool guidance is in `reference/`.

Scripts are in this skill's `scripts/` directory. They are Java source files:
run each with `java` by that path, from the project root (Claude Code:
`java ${CLAUDE_SKILL_DIR}/scripts/Outcomes.java`; other agents: the skill's
directory plus `scripts/Outcomes.java`). They need JDK 17 or later on the `PATH`, and
run the same in Bash, PowerShell and cmd. On Windows, run the Gradle wrapper
as `.\gradlew.bat` where this skill says `./gradlew`.

## Guardrails

1. Stop on a dirty working tree. If the current branch is the default branch,
   create `sterling/fix-findings` first. Never push, never open a PR.
2. This skill may change business code and tests, and nothing else: no
   `sterling { }` settings, no `gradle.properties`, no build files, except a
   SpotBugs exclude filter the project already has, for a last-resort
   suppression.
3. Never lower a coverage threshold, add to `coverage.excludes`, call
   `errorProne { disable(...) }` or `warn(...)`, switch a tool off or move the
   profile down.
   Never mark a package `@NullMarked` or remove it to make findings go away,
   and never add a `@Generated` annotation to dodge coverage.
4. Never change an existing test to make it pass; a failing existing test is
   a finding to report.
5. Decide from task outcomes and the findings list, not from Gradle's log
   text. Never use `--no-verify`, `-x <task>` or `--offline`.
6. A change that alters behaviour on purpose (a null check that now throws) is
   reported, with the reason.
7. Stop after 5 rounds and report what's left.

## 1. Find what fails

Run `java scripts/Outcomes.java -q stlInfo --json` once and read the lines that start
with `{`, one per module (the script adds one `outcomes:` line after them).
Each names the module's findings file in `findings`, relative to the module's
directory, `projectDir`, which is relative to the project root. Read the
thresholds there too: `coverage.instruction`, `coverage.branch`,
`coverage.instructionFloor`, and `profile`, and whether `newCodeFrom` is set in
`errorProne`, `spotbugs` or `coverage`: that tool then fails only on what the
branch changed. When the lines' `sterling` version
is older than 0.7.0, which wrote no findings file, stop, changing nothing, and
point to the `upgrade` skill. A module without `java`, such as a root that only
groups others, has no `findings` key and nothing to fix.

Then run `java scripts/Outcomes.java stlCheck --continue` and read
`build/sterling-agent/outcomes.json`: which tasks are `FAILED`. The tasks are
listed alphabetically, not in execution order. Then read each module's
findings file, `<projectDir>/<findings>`. It's JSON: a first line naming the
project, then one finding per line, each like:

```json
{"tool":"NullAway","rule":"NullAway","severity":"error","file":"src/main/java/app/U.java","line":5,"message":"dereferenced expression 'g.get()' is @Nullable","task":":core:compileJava"}
```

- `tool` is `ErrorProne`, `NullAway`, `javac`, `SpotBugs` or `JaCoCo`, and
  `rule` the check, bug pattern or coverage counter, or null.
- `file` is relative to the module's directory: open
  `<projectDir>/<file>`. `file` and `line` are null where there is no place,
  such as a coverage total.
- `severity` is `error` when the finding fails the gate. On `LENIENT` every
  compile finding is a `warning` and nothing fails: there, the warnings are the
  list to fix. Elsewhere fix the errors first.
- `newCode` is `true` for a finding on changed code and `false` elsewhere, when
  that tool's `newCodeFrom` is set. Fix the `true` ones first, even on `LENIENT`.
  Leave the `false` ones that are warnings, and give their count in the report,
  unless the user asked for the old findings too: they don't fail the gate, and
  editing their files makes more old lines new. An `error` with `false` still
  fails, so fix it. Before 0.14.0 there is no `newCode`.
- `helpUri` is the page that explains the rule, or null.
- `task` is the task that found it. The file keeps each task's last result, so
  a finding whose task isn't in this run's `outcomes.json` is from an earlier
  run: Gradle skipped the task because one it depends on failed. Leave those
  for the next round. From Sterling 0.8.0, `stale: true` marks one whose
  severity came from another profile; leave it too. A compile task in the
  file's `notCompiled` has never run, so its findings aren't known yet.

Gradle skips what depends on a failed compile, so the first run shows compile
findings only. Each round runs the gate again and finds the next layer.

## 2. Fix, in this order

One commit per tool (compile findings from Error Prone and NullAway share one),
formatting last so its diff is the formatter's. Conventional
Commit subjects: `fix:` for code, `test:` for new tests, `style:` for `stlFmt`.

0. **Automatic fixes** (once, in round 1, before the numbered steps). Skip this
   when any `newCodeFrom` is set: `stlFix` rewrites old files too, and every line
   it touches becomes new code. Otherwise run
   `java scripts/Outcomes.java stlFix` on its own. It changes sources, so it never
   shares a Gradle run with `stlCheck` or another verification task, and it
   also formats what it touches. If it changed files, commit them alone as
   `fix: apply Error Prone's fixes with stlFix`, after checking
   `git diff --cached --name-only` lists only `.java` files, then run
   `java scripts/Outcomes.java stlCheck --continue` again: what's left is yours to
   fix. It patches only `errorProne.patchChecks`, so most findings remain.
1. **Compile findings** (`ErrorProne`, `NullAway`, `javac`): `reference/error-prone.md`
   and `reference/nullaway.md`. Re-run `java scripts/Outcomes.java stlLint` until
   `compileJava` and `compileTestJava` succeed and, on `LENIENT`, where they
   succeed anyway, the findings files list no compile finding (with
   `errorProne.newCodeFrom` set, none with `newCode: true`; the compiles succeed
   then too, and `stlLintNewCode` is what fails). A `RequireExplicitNullMarking`
   finding is the exception: its fix is marking the package `@NullMarked`, which
   guardrail 3 forbids here. Leave it, and report it with a pointer to the
   `null-mark-packages` skill.
2. **SpotBugs** (`stlBugs`, or `stlSec` before 0.9.0): `reference/spotbugs.md`.
3. **Coverage** (`stlCov`): `reference/coverage.md`. Write tests for the
   files the `JaCoCo` findings list; with `coverage.newCodeFrom` set, for the
   changed lines they list, and for the files too when the whole project is
   below `coverage.instructionFloor`.
4. **Formatting** (`stlFmtCheck`): `java scripts/Outcomes.java stlFmt`, commit alone;
   no commit when it changed nothing.

Each fix addresses the cause the finding names. Prefer a fix that keeps public
signatures; when only a signature change works, make it and list it in the
report. Add tests as new test classes beside the existing ones; don't edit
existing test methods. A finding that is wrong is
suppressed, last, as below.

## 3. Suppress as a last resort

Only for a finding that is wrong, never for one that is inconvenient.

- Error Prone and NullAway: `@SuppressWarnings("CheckName")` on the smallest
  scope, with a comment on the line above giving the reason.
- SpotBugs: a `<Match>` in the project's existing `spotbugs.excludeFilter`
  file, with an XML comment giving the reason. If the project has none,
  report the finding instead; creating the filter is a build change.

Every suppression is listed in the report: file, check, reason.

## 4. Repeat, then report

Run `java scripts/Outcomes.java stlCheck --continue` again after each round, until
`stlCheck` succeeds or round 5 ends. On `LENIENT`, `stlCheck` succeeds while
compile warnings remain, so there it's done when the findings files list no
compile finding either (with `newCode: true`, when `errorProne.newCodeFrom` is
set). The report lists:

- the rounds: what failed, what was fixed, the commits (SHA and subject)
- the final outcome of `stlCheck`, from the task outcomes
- every suppression with its reason, and every behaviour change
- what is left, with the findings' counts, and why it was left; with a
  `newCodeFrom` set, the count of old findings the gate doesn't fail on
- any existing test that fails
