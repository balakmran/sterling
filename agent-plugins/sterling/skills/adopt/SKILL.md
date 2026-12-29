---
name: adopt
description: >-
  Add Sterling (dev.balakmran.sterling), the code-quality gate for Java 21+
  Gradle builds (google-java-format, Error Prone, NullAway with JSpecify,
  SpotBugs, JaCoCo), to a new or existing Gradle project, as a short series of
  reviewable commits: plugin, one reformat commit hidden from git blame, the
  project's duplicate tool config removed, Error Prone's automatic fixes
  applied, a SpotBugs baseline when asked, coverage thresholds set from the
  measured value or held to new code only, and a pre-commit hook. Use when asked
  to add, set up or adopt Sterling, or to add a quality gate, Error Prone or
  NullAway to a Gradle Java project. Stops with a clear message when Gradle is
  below 9.0 or the JDK is below 21.
license: Apache-2.0
allowed-tools: Bash(java ${CLAUDE_SKILL_DIR}/scripts/Detect.java) Bash(java ${CLAUDE_SKILL_DIR}/scripts/Outcomes.java:*) Bash(java ${CLAUDE_SKILL_DIR}/scripts/Coverage.java:*)
metadata:
  sterling-version: "0.13.0" # x-release-please-version
---

# Adopt Sterling

Sterling runs five tools behind one task, `stlCheck`, tuned by one profile.
This skill adds it to a Gradle project and leaves the result as commits a
person can review. It applies the Sterling version in this file's frontmatter
(`metadata.sterling-version`), never "latest".

Scripts are in this skill's `scripts/` directory. They are Java source files:
run each with `java` by that path, from the project root (Claude Code:
`java ${CLAUDE_SKILL_DIR}/scripts/Detect.java`; other agents: the skill's
directory plus `scripts/Detect.java`). They need JDK 17 or later on the `PATH`, and
run the same in Bash, PowerShell and cmd. On Windows, run the Gradle wrapper
as `.\gradlew.bat` where this skill says `./gradlew`. Reference pages are
in `reference/`.

## Guardrails

These hold for the whole run.

1. Stop on a dirty working tree. If the current branch is the default branch,
   create `sterling/adopt` first. Never push, never open a PR.
2. Change build files, `gradle.properties`, `.git-blame-ignore-revs`, hook
   config, a SpotBugs baseline file, and what `stlFmt` and `stlFix` rewrite,
   and nothing else. Never change business
   logic or tests. If a step needs that, stop and point to the
   `fix-findings` skill.
3. Never lower a threshold below the measured value, never switch a check or
   tool off, and never add a suppression or exclude without saying which,
   where and why in the report.
4. Decide from task outcomes (`java scripts/Outcomes.java`), `stlInfo --json` and
   report files, never from Gradle's log text.
5. Never upgrade Gradle, the wrapper, the toolchain or the daemon JVM. Never
   write an agent's project or workspace plugin settings.
6. Never use `--no-verify`, `-x <task>` or `--offline` to get something to pass.
7. Show the plan and wait for confirmation before the first change, unless the
   request already explicitly approved the plan. Asking to adopt Sterling is not
   pre-approval: if you cannot ask (for example, in a non-interactive session)
   and the request did not explicitly pre-approve the plan, show the plan, ask
   for confirmation, and stop without creating a branch or changing any file.
   Create the branch (guardrail 1) once the plan is confirmed.
8. End with the report (below).

## 1. Detect

Run `java scripts/Detect.java`. It prints one JSON document and exits 3 when the
project is unsupported: no wrapper, Gradle below 9.0, the Gradle daemon on a
JDK below 21, or a Java toolchain below 21. Then `supported` is false and
`stopReason` says what to upgrade (the `projects` list is then absent). **Stop
there**, even when the request pre-approved every step: tell the user, change
nothing, create no branch and make no commit. Never offer to do the upgrade.

Otherwise read: `git` (clean? default branch? `hookManager`,
`blameIgnoreRevs`), `versionCatalog`, `buildLogic`, `sterlingVersion` (already
applied? null unless a project applies the plugin), and per project in
`projects`: `plugins`, `toolchain`, `dependencies` (Lombok, MapStruct, Error
Prone, NullAway, JSpecify), `generatedSourceDirs`, `javaSources`,
`nullMarkedPackages`, `fourSpaceIndentShare`, `jacocoRules`. If `git.clean` is
false, stop and ask the user to commit or stash. If Sterling is already
applied, stop and point to the `upgrade` skill. Also read the build scripts
for what detection can't see: Spotless steps, SpotBugs settings,
`options.errorprone` options and JaCoCo excludes.

## 2. Classify and plan

**New** when no Java project has more than 5 main sources or the user says so;
**existing** otherwise. Build the plan from `reference/plan-template.md`,
show it, and wait for confirmation (guardrail 7). It names:

- where the plugin goes: the version catalog and `plugins { }`, or the
  `build-logic`/`buildSrc` convention plugin when the build has one (see
  `reference/multi-module.md`). A catalog may already declare Sterling while
  no project applies it (`sterlingVersion` is then null): reuse that entry and
  set it to this skill's version, rather than add a second one
- `format.style`: `GOOGLE` unless the user picks `AOSP`. When
  `fourSpaceIndentShare` is 50 or more in the Java projects, say that `AOSP`
  (4-space indentation, same formatter) would make the reformat far smaller,
  and let the user choose when you can ask. When the plan is already
  pre-approved and you can't ask, or the request already named a style, use
  that style and say in the report that `AOSP` would have shrunk the reformat
- the `stlFix` commit (commit 5): Error Prone's own fixes, such as `@Override`
  and type-use annotation placement, applied across the sources. Ask for the
  user's go-ahead; when the plan is already pre-approved, you can't ask, and
  the request didn't approve `stlFix`, skip it and say so in the report
- the SpotBugs baseline (commit 7), when SpotBugs reports findings at
  `STANDARD`: offer it; the user decides
- new-code coverage (commit 6), when a module's measured coverage is below
  `STANDARD`'s thresholds (80% instructions, 70% branches): offer
  `coverage.newCodeFrom` set to the default branch, as an alternative to
  thresholds set from today's measurement. The user decides. Recommend
  `format.ratchetFrom` with it: this branch's own commits are new code, so
  after a full reformat nearly every line is, and the branch can't pass
  `STANDARD` until it's merged (step 8)
- new-code gating (commit 7), when the compile findings or SpotBugs's are too
  many to fix up front: offer `errorProne.newCodeFrom` and
  `spotbugs.newCodeFrom` set to the default branch, so `STANDARD` fails only on
  findings on changed lines, and nothing old has to be fixed or baselined
  first. The user decides. The warning about this branch's own commits applies
  here too: the reformat's and `stlFix`'s lines are new until it's merged, so
  recommend `format.ratchetFrom` with it, or stay on `LENIENT` until then
  (step 8)
- the reformat commit, or `format.ratchetFrom` instead, which formats only
  changed files and skips the reformat and blame commits (needs the base
  branch fetched in CI)
- the duplicate config to remove (`reference/duplicate-config.md`)
- the hook and where it goes (`reference/hooks.md`)
- what detection couldn't tell

## 3a. New project

1. Add the plugin as in 3b commit 1 (last in `plugins { }` when there is no
   catalog or convention plugin) and `stlFmt` the sources; commit both as
   `build: add Sterling <version>`. No `sterling.profile`: the default is
   `STANDARD`. There is no separate reformat or blame commit.
2. `java scripts/Outcomes.java stlCheck`. If it fails, report the failing tasks and
   point to `fix-findings`; don't lower anything.
3. Add the hook (`reference/hooks.md`) and commit it as
   `chore: check formatting before every commit`.

## 3b. Existing project

Commit in this order, one commit each, with Conventional Commit subjects.
After each, `git status` is clean.

1. **`build: add Sterling <version> at LENIENT`.** Add the plugin (version
   catalog entry and `alias(...)`, or `id("dev.balakmran.sterling") version
   "<version>"`; Groovy builds use `id 'dev.balakmran.sterling' version
   '<version>'`) and `sterling.profile=lenient` in `gradle.properties`. Sterling
   refuses to configure beside the `com.github.spotbugs` plugin or Spotless's
   `googleJavaFormat()` step, and another Java formatter there, such as
   `palantirJavaFormat()` or `eclipse()`, could decide the layout of commit 2,
   so remove exactly those in this commit and name
   them in its body. A project's own `formatAnnotations()` step stays: it only
   clashes when `format.formatAnnotations` is on, which the skill never sets; the rest of the duplicates go in
   commit 4. A `spotbugs { }` block and its `com.github.spotbugs.snom` imports
   can't compile without that plugin, so move those settings to
   `sterling { spotbugs { } }` in this commit (see `reference/settings.md` for
   the types), put their values in the commit body, and drop the SpotBugs
   plugin dependency from `build-logic` with them. Apply Sterling after any plugin it replaces. Then
   `java scripts/Outcomes.java compileJava compileTestJava` must succeed: `LENIENT`
   reports Error Prone's and NullAway's errors as warnings, so it does unless
   the project fails to compile for another reason. If it fails, stop and
   hand over to `fix-findings` (with the user's go-ahead).
2. **`style: reformat with google-java-format <version>`.** Skip this and
   commit 3 when using `format.ratchetFrom`, or when `stlFmt` changes nothing:
   the sources were already formatted, and the report says so and leaves out
   the `blame.ignoreRevsFile` step. Take `<version>` from
   `format.versions["google-java-format"]` in `java scripts/Outcomes.java -q
   stlInfo --json`, run now that commit 1 applies Sterling, never from memory.
   Set `format.style` first when it isn't `GOOGLE`, in commit 1. Run `java scripts/Outcomes.java stlFmt`, commit only that: stage with
   `git add -A` and check `git diff --cached --name-only` lists nothing but
   `.java` files. Then verify it's formatting only: run `stlFmt` again and
   `git status --porcelain` must be empty, and `java scripts/Outcomes.java
   stlFmtCheck` must succeed. In task outcomes, `UP_TO_DATE` with exit code 0
   counts as success.
3. **`chore: ignore the reformat in git blame`.** Add a comment line to
   `.git-blame-ignore-revs` (create it if missing), then let git write the
   reformat commit's full SHA under it, with no SHA typed by hand: right after
   the reformat commit, `git rev-parse HEAD >> .git-blame-ignore-revs` in Bash
   or cmd, `git rev-parse HEAD | Add-Content .git-blame-ignore-revs` in
   PowerShell (whose `>>` can write UTF-16). Then `git cat-file -t` with the
   SHA as the file now reads must print `commit`.
   Tell the user in the report to run `git config blame.ignoreRevsFile
   .git-blame-ignore-revs`; don't change git config.
4. **`build: let Sterling own the tool configuration`.** Remove what
   `reference/duplicate-config.md` lists. Move each setting to its Sterling
   equivalent in the same commit. After this,
   `java scripts/Outcomes.java stlInfo stlFmtCheck compileJava` must succeed and
   `java scripts/Outcomes.java -q stlInfo --json` must show what you moved. With the
   project's own `disableAllChecks` gone, Error Prone runs, but `LENIENT`
   reports its errors as warnings; if compilation fails anyway, stop and hand
   over to `fix-findings`.
5. **`fix: apply Error Prone's fixes with stlFix`** (with the go-ahead; skip
   when `java scripts/Outcomes.java stlFix` changes nothing). Run `java scripts/Outcomes.java
   stlFix` on its own: it changes sources, so it never shares a Gradle run with
   `stlCheck` or another verification task. Commit only that: stage with
   `git add -A` and check `git diff --cached --name-only` lists nothing but
   `.java` files. Then verify: run `stlFix` again and `git status --porcelain`
   must be empty, and `java scripts/Outcomes.java compileJava compileTestJava` must
   succeed. The checks it patches are `errorProne.patchChecks`; don't add to
   them.
6. **`build: set coverage thresholds from the measured value`.** When the user
   chose `errorProne.newCodeFrom` in the plan, make commit 7's `build: gate only
   new code` before this one: this step compiles at `STANDARD`, which an old Error
   Prone or NullAway error stops until findings are gated. Run
   `java scripts/Outcomes.java test jacocoTestReport -Psterling.profile=standard`,
   which runs every `Test` task with the agent on. For each module, take
   `coverage.reports.xml` from `java scripts/Outcomes.java -q stlInfo --json` (one
   line per module, `project` names it). The path is relative to that module's
   directory, which the same line's `projectDir` gives relative to the project
   root (it needn't match the project's name), so prefix `projectDir`, and run
   `java scripts/Coverage.java <that file>` from the project root. Put the rounded-down values in that
   module's own build script: `sterling { coverage { instruction = N; branch = M } }`,
   even when a convention plugin applies Sterling. A module with `branches` of 0
   gets `branch = 0`; say so in the report. Never set a value above the
   measurement. A minimum the project set before that was higher than the
   measurement was not being enforced: report it, don't keep it.
   **New-code alternative**, only when the user chose it in the plan and the
   project is a git repository whose default branch exists locally (check with
   `git rev-parse --verify origin/main` or `main`): instead of thresholds from
   the measurement, put `sterling { coverage { newCodeFrom = "<ref>" } }` in the
   module's own build script (or once in the convention plugin) and leave
   `coverage.instruction` and `coverage.branch` at the profile's values, which
   then apply to the lines a branch changes. Verify with `java scripts/Outcomes.java
   stlCov -Psterling.profile=standard` (coverage is off at `LENIENT`, so
   without the flag nothing is measured): `stlCovNewCode` must run. It
   measures the lines this branch changed since the reference, the reformat's
   and `stlFix`'s included, so it fails when those have no tests; that is
   expected, and step 8 says what follows. Don't write tests for them. A module
   with no tests at all fails whatever changed: give that one thresholds from
   the measurement (0) instead. Say in
   the report that CI needs `fetch-depth: 0` (see Sterling's CI guide). A
   project without a git repository gets thresholds from the measurement as
   before.
7. **`build: baseline the existing SpotBugs findings`**, only when `stlBugs` is
   the one task that fails at `STANDARD` (run `java scripts/Outcomes.java stlCheck
   -Psterling.profile=standard --continue` and read the outcomes) and the user
   agrees: in each module whose `spotbugsMain` failed, set `sterling {
   spotbugs { baselineFile = file("config/spotbugs/baseline.xml") } }` in its
   build script, then run that module's `stlBugsBaseline` at `STANDARD`, which
   writes the file: `java scripts/Outcomes.java stlBugsBaseline
   -Psterling.profile=standard` in a single-module build, the module's own
   task in a multi-module one, such as `java scripts/Outcomes.java
   :billing:stlBugsBaseline -Psterling.profile=standard`. Never run a bare
   `stlBugsBaseline` from the root of a multi-module build: it fails in every
   module without a baseline. It logs how many findings it wrote; commit the
   files with the build scripts. Only new findings then fail. Report the
   number of findings baselined per module and that the baseline is a debt to
   pay down; never baseline to hide a finding in code you changed. Never copy
   `build/reports/spotbugs/main.xml` over a baseline: a run with one reports
   only the new findings.
   **New-code alternative**, for these findings and Error Prone's and
   NullAway's, only when the user chose it in the plan and the reference exists
   locally, as in step 6: put `sterling { errorProne { newCodeFrom = "<ref>" };
   spotbugs { newCodeFrom = "<ref>" } }` in the same places as step 6's settings,
   and commit it as `build: gate only new code`. Set only the one the user
   chose; with `spotbugs.newCodeFrom` alone in place of the baseline, take no
   baseline. Leave `errorsAsWarnings` alone: `LENIENT` sets it, and
   `errorProne.newCodeFrom` has no effect until the profile is `STANDARD`.
8. **`build: move to STANDARD`**, only if `java scripts/Outcomes.java stlCheck
   -Psterling.profile=standard` succeeds: remove `sterling.profile` from
   `gradle.properties` (delete the file if it's empty and new). Otherwise stay
   on `LENIENT` and list in the report each failing task, with its findings'
   count, and point to `fix-findings`. With `coverage.newCodeFrom`
   set, a failing `stlCovNewCode` is this branch's own changes (step 6), not
   findings to fix. The same goes for a failing `stlLintNewCode` or
   `stlBugsNewCode` with `errorProne.newCodeFrom` or `spotbugs.newCodeFrom` set:
   the reformat made old lines new. When these are the only failures, stay on
   `LENIENT` and say in the report to remove `sterling.profile` in a change after
   this branch is merged, when those lines are no longer new.
9. **`chore: check formatting before every commit`.** The hook, from
   `reference/hooks.md`, committed as config so the team gets it. Never run
   `prek install` or touch `.git/hooks`: the report asks the user to.

## 4. Report

Finish with:

- what you ran (the scripts and tasks) and what each returned
- the commits: SHA and subject
- the final `java scripts/Outcomes.java -q stlInfo --json`, summarised: profile,
  format style, thresholds per module
- everything left off, kept, suppressed or excluded, with why: Checkstyle and
  PMD (left alone), a project tool version newer than Sterling's (kept), a
  `branch = 0` module, a SpotBugs baseline (per module, with the count of
  findings it hides), a `newCodeFrom` (findings elsewhere are only reported, and
  a change can cause one on a line it didn't touch), a profile left on `LENIENT`
- what the user does next: `git config blame.ignoreRevsFile
  .git-blame-ignore-revs`; `prek install` (or the project's hook manager) so
  the hook runs; mark the packages `@NullMarked` with the `null-mark-packages`
  skill, a few per run (`nullAway.packages.unmarked` in `stlInfo --json` lists
  what's left); run `STRICT` in CI with `-Psterling.profile=strict`; and, if
  the profile is `LENIENT`, run the `fix-findings` skill

## Sterling settings this skill uses

Only these exist, so only these appear in a plan: `format.style`,
`format.ratchetFrom`, `errorProne.disable(...)`, `errorProne.warn(...)`,
`errorProne.error(...)`, `errorProne.newCodeFrom`, `nullAway.jspecifyMode`,
`spotbugs.effort`, `spotbugs.reportLevel`, `spotbugs.excludeFilter`,
`spotbugs.baselineFile`, `spotbugs.newCodeFrom`,
`coverage.instruction`, `coverage.branch`, `coverage.newCodeFrom`,
`coverage.instructionFloor`, `coverage.testTasks`, `coverage.excludes`. `reference/settings.md` says when
each applies.
