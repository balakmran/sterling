---
name: upgrade-sterling
description: >-
  Upgrade Sterling (dev.balakmran.sterling) in a Gradle project to the version
  this skill was released with, following the upgrade notes: the version bump
  and any setting changes in one commit, a separate reformat commit only when
  `stlFmtCheck` fails after the bump, then a gate run that reports new
  findings. Use
  when asked to upgrade or update Sterling, or when the project's Sterling is
  older than this skill's.
license: Apache-2.0
allowed-tools: Bash(${CLAUDE_SKILL_DIR}/scripts/outcomes.sh:*) Bash(${CLAUDE_SKILL_DIR}/scripts/coverage.sh:*)
metadata:
  sterling-version: "0.4.1" # x-release-please-version
---

# Upgrade Sterling

Moves a project to the Sterling version in this file's frontmatter
(`metadata.sterling-version`), never to "latest". Scripts are in this skill's
`scripts/` directory; run them by that path (Claude Code:
`${CLAUDE_SKILL_DIR}/scripts/outcomes.sh`) from the project root.

## Guardrails

1. Stop on a dirty working tree. If the current branch is the default branch,
   create `sterling/upgrade-sterling` first. Never push, never open a PR.
2. Change only the Sterling version, the settings the upgrade notes name, and
   what `stlFmt` rewrites. Never change business logic or tests, and never fix
   the findings an upgrade brings: report them and point to the
   `fix-sterling-findings` skill.
3. Never lower a threshold, disable a check, move the profile down, or add a
   suppression or exclude to make the gate pass.
4. Never upgrade Gradle, the wrapper, the toolchain or the daemon JVM. Never
   write an agent's project or workspace plugin settings.
5. Decide from task outcomes and `stlInfo --json`, not from Gradle's log text.
   Never use `--no-verify`, `-x <task>` or `--offline`.
6. Show the plan and wait for confirmation before the first change, unless the
   request already approved it.

## 1. Read the current version

Run `scripts/outcomes.sh -q stlInfo --json` and read `sterling` (the version
in use), the formatter's `google-java-format` version, and each tool's `version` and
`versionSource`. A 0.1.0 project has no `--json`: the run fails (`outcomes.sh` still exits 0
and records `exitCode` 1), which is the signal to read the version in
`gradle/libs.versions.toml` or the `plugins { }` block of the build scripts or
convention plugin, and read the text `scripts/outcomes.sh stlInfo` prints for
the formatter's version.

Stop, changing nothing, when:

- Sterling isn't applied: point to the `adopt-sterling` skill
- the project is already at this skill's version, or newer: say so, and that a
  newer one needs an update of the agent plugin
- the project is at a version more than one minor release behind: upgrade one
  minor at a time, and say so (this skill covers the notes for its own release)

## 2. Read the upgrade notes and plan

Fetch the notes for the target version from
`https://raw.githubusercontent.com/balakmran/sterling/v<version>/docs/upgrading.md`
(the section from the project's version to this one). Don't use the
changelog: its entries are commit subjects. If the page can't be fetched, stop
and say so.

Show a plan: the version bump, each setting the notes change, each exclude or
option they make redundant, whether the notes say `stlFmtCheck` can fail after
the bump (a changed google-java-format version, or a changed default such as
0.3.0's `formatAnnotations`), and what may add findings. Wait for confirmation (guardrail 6).

## 3. Commits

1. **`build: upgrade Sterling to <version>`**: the version in the catalog or
   `plugins { }` block (or the `build-logic` dependency), and every change the
   notes call for in the same commit. The notes for 0.2.0 to 0.3.0 call for no
   setting changes: every change in them is a new default. Don't set
   `format.formatAnnotations` (it would keep the old layout, which is the
   user's call: name it in the report), and don't touch a project's own
   `formatAnnotations()` step. Keep `format.style` and `format.ratchetFrom` as
   they are. From 0.4.0, `format.ratchetFrom` also sets `coverage.newCodeFrom`,
   so a project that sets it is measured on new code only: leave that as it
   is, and say in the report what changed and that CI needs `fetch-depth: 0`;
   `newCodeFrom.convention(null)` in `sterling { coverage { } }` keeps
   whole-project coverage, which is the user's call (`= null` doesn't do it). A tool version override (Error Prone, NullAway, JSpecify,
   SpotBugs, JaCoCo) that the new Sterling's version meets or exceeds is
   removed; a newer override stays, reported. When notes name an option or an
   exclude the new version makes redundant, remove exactly those, and what the
   removal leaves empty: a `tasks.withType<JavaCompile>` or `sterling { }`
   block with nothing in it, and an import nothing uses. From 0.4.x to 0.5.0,
   `AcknowledgeRestrictiveAnnotations` is on in every profile: in a project
   with `@NullMarked` packages it can add `[NullAway]` findings where marked code
   dereferences a `@Nullable` from unmarked code or a library. Change no setting
   for it; list it in the report with the gate's result, and point to
   `null-mark-packages` for the unmarked packages.
2. Decide the reformat from the check, not from the formatter's version: after
   commit 1 run `scripts/outcomes.sh stlFmtCheck`. If it fails (a changed
   google-java-format version, or a changed default such as 0.3.0's
   `formatAnnotations`, which leaves files that 0.2.0 formatted differently),
   run `scripts/outcomes.sh stlFmt` and commit it alone as
   `style: reformat with google-java-format <version>` (the version from
   `stlInfo --json`), then verify it's formatting only (stage with
   `git add -A`; `git diff --cached --name-only` lists only `.java` files) and
   append its SHA, with a comment, to `.git-blame-ignore-revs` in a third
   commit, `chore: ignore the reformat in git blame`. When `stlFmtCheck`
   passes, make no reformat commit.
3. If the notes say coverage's counted tasks or excluded classes changed
   (0.2.0 to 0.3.0 doesn't change what is counted; the `coverage` block of
   `stlInfo --json` shows what applies), re-measure: `scripts/outcomes.sh test jacocoTestReport`, then for each
   module run `scripts/coverage.sh <coverage.reports.xml from stlInfo --json>`.
   Report the new numbers against the thresholds, and say when they are now
   well above them: raising a threshold is the user's call, so leave it. Never
   lower one, even when the measurement is below it.

## 4. Run the gate and report

Run `scripts/outcomes.sh stlCheck --continue`. New findings from tool bumps are
reported with their tasks, not fixed, and the profile is not lowered. The
report lists:

- the version change, and the notes' section it followed
- the commits (SHA and subject)
- every setting or exclude removed, and every override kept, with why
- whether `stlFmtCheck` failed after the bump, and so whether there is a reformat
  commit, and why (a new formatter version or a changed default)
- the outcome of `stlCheck`, from the task outcomes, and a pointer to
  `fix-sterling-findings` when it failed
- the new coverage numbers when they changed
