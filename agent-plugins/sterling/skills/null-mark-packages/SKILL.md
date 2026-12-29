---
name: null-mark-packages
description: >-
  Mark a Gradle project's unmarked main packages @NullMarked so NullAway checks
  them (Sterling, dev.balakmran.sterling): a bounded, leaf-first batch of up to
  5 packages per run, one commit each. Swaps Spring, javax, jakarta, JetBrains
  and FindBugs nullness annotations for JSpecify's @Nullable, keeps Bean
  Validation's @NotNull, fixes what NullAway then reports, and offers to turn on
  nullAway.requireExplicitNullMarking once every package is marked. Use when
  asked to mark packages @NullMarked, migrate to JSpecify, get from "N of M main
  packages @NullMarked" to all of them, or turn on explicit null marking.
license: Apache-2.0
allowed-tools: Bash(java ${CLAUDE_SKILL_DIR}/scripts/Outcomes.java:*)
metadata:
  sterling-version: "0.13.0" # x-release-please-version
---

# Mark packages @NullMarked

NullAway checks only packages marked `@NullMarked`, so a project adopts it one
package at a time. This skill takes a bounded batch of the unmarked ones and
marks each in a commit of its own. Annotation rules, the type-use placement and
the NullAway fixes are in `reference/annotations.md`.

Scripts are in this skill's `scripts/` directory. They are Java source files:
run each with `java` by that path, from the project root (Claude Code:
`java ${CLAUDE_SKILL_DIR}/scripts/Outcomes.java`; other agents: the skill's
directory plus `scripts/Outcomes.java`). They need JDK 17 or later on the `PATH`, and
run the same in Bash, PowerShell and cmd. On Windows, run the Gradle wrapper
as `.\gradlew.bat` where this skill says `./gradlew`.

## Guardrails

1. Stop on a dirty working tree. If the current branch is the default branch,
   create `sterling/null-mark-packages` first. Never push, never open a PR.
2. Change the Java sources of the packages in the batch, and nothing else: no
   `sterling { }` settings, no build files, no `gradle.properties`. The one
   exception is `nullAway.requireExplicitNullMarking`, in step 5, with the
   user's yes. A `package-info.java` in `main` marks the test package of the
   same name too, so NullAway can report there: fix those with a null check or
   `@Nullable`, and never remove a test, weaken an assertion or change what one
   expects.
3. Never add `@NullUnmarked` unless the user approves that package by name;
   never remove a `@NullMarked`. Never touch Bean Validation's `@NotNull`
   (`jakarta.validation` or `javax.validation`). Never switch NullAway or
   another tool off, call `errorProne { disable(...) }`, lower a threshold or
   move the profile down.
4. Decide from task outcomes and `stlInfo --json`, not from Gradle's log text.
   Never use `--no-verify`, `-x <task>` or `--offline`.
5. A change that alters behaviour on purpose (a null check that now throws or
   returns early) is reported, with the reason.
6. Never write an agent's project or workspace plugin settings.

## 1. Read what is left

Run `java scripts/Outcomes.java -q stlInfo --json` and read the lines that start with
`{` (one per module; the script adds a last `outcomes:` line). From each,
`nullAway.packages.unmarked` lists the dotted names of the main packages with
neither `@NullMarked` nor `@NullUnmarked`; `total`, `nullMarked` and
`nullUnmarked` beside it say how far along the module is; `""` is the default
package. `findings` names the module's findings file, relative to the module's
directory, `projectDir`, which is relative to the project root: what NullAway
reports is read from `<projectDir>/<findings>`.

Stop, changing nothing, when:

- `nullAway` is missing, or `active` is false: NullAway is off, and the user
  decides whether to turn it on
- the line's `sterling` version is older than 0.7.0, which wrote no findings
  file: point to the `upgrade` skill
- every `unmarked` list is empty: nothing to mark. Go to step 5

Then run `java scripts/Outcomes.java stlLint stlFmtCheck test --continue`. A batch
starts from a green build, because a failure later has to be this skill's. If
anything failed, stop and point to `fix-findings`. On `LENIENT`, NullAway's
findings are warnings and `stlLint` succeeds with them, so a `NullAway` finding
in a findings file counts as a failure too.

With `errorProne.newCodeFrom` set in `stlInfo --json`, NullAway's findings on old
lines don't fail either, and the project may already have some. Then don't stop
for them: note each `NullAway` finding now in the findings files (`file`, `line`
and `message`) as the old ones, and start. The gate alone can't tell you when a
package is done, because marking it reports findings on lines nobody changed.

## 2. Choose the batch and confirm

When the request names packages, use them. Otherwise propose at most 5, leaf
first: for each unmarked package, read the `import` lines of the Java files in
its directory, and rank first the ones that import no other unmarked package of
the project, fewest files first. Marking a package after the ones it calls
means NullAway already sees their `@Nullable`s; marking a caller first leaves
holes at the boundary. A package that imports an unmarked one waits for it,
unless the batch includes that one.

Show the batch (package, module, file count, and why this order) and say how
many remain. Wait for the user's confirmation, unless the request already named
the packages or approved the batch. Never take more than 5 packages in a run;
say that `unmarked` still has more and the skill can run again.

## 3. Mark each package

For each package in order, do all of this, then commit it (step 4) before the
next. The package's directory holds its Java files in the module's main source
set; a sub-package is a package of its own.

1. **Mark it.** In `package-info.java`: replace `@NonNullApi`,
   `@NonNullFields` or `@ParametersAreNonnullByDefault` with `@NullMarked`,
   keeping its comment, or create the file. The default package `""` can't have
   one: annotate each of its top-level classes with `@NullMarked` instead, and
   say in the report that moving them into a package would be the better fix.
2. **Swap the legacy annotations** in the package's files, as in
   `reference/annotations.md`: to `org.jspecify.annotations.Nullable`, in the
   type-use position, removing the redundant non-null ones and the imports
   nothing uses. Bean Validation stays as it is.
3. Run `java scripts/Outcomes.java stlFix` on its own: it moves `@Nullable` into the
   type-use position (`AnnotationPosition`) and never shares a Gradle run with
   a verification task. If it changed a file outside this package, restore that
   file with `git restore <file>` and say so in the report.
4. **Fix what NullAway reports.** Run `java scripts/Outcomes.java stlLint --continue`
   and read each module's findings file: the `NullAway` findings, with `file`
   relative to the module's directory. Resolve each finding with `@Nullable` where null
   is a real value, a null check, or a narrow `@SuppressWarnings` with a reason
   comment, as `reference/annotations.md` says. Findings in an already marked
   package that calls this one are fixed there. Repeat until `stlLint` succeeds
   and the findings files list no `NullAway` finding (on `LENIENT` they are
   warnings, so `stlLint` succeeds with them), at most 3 rounds. With
   `errorProne.newCodeFrom` set, clear every `NullAway` finding in the package,
   its tests included, and every one in its callers that isn't among the old
   ones, whatever its `newCode` says; the old ones elsewhere stay.
5. **Verify**: `java scripts/Outcomes.java stlLint stlFmtCheck test --continue`. When
   `stlFmtCheck` fails, run `java scripts/Outcomes.java stlFmt` on its own and verify
   again; restore any file outside the package that it changed. Success means
   all three tasks succeed and no `NullAway` finding is left, other than the old
   ones noted in step 1. Don't run `stlCheck` here: with
   `coverage.newCodeFrom` set, `stlCovNewCode` would fail an annotation-only
   diff, which is no reason to stop; step 6 reports it.

A package that still fails after the rounds is left alone. Undo its uncommitted
changes (`git restore .`, and delete a `package-info.java` you created), say
which findings stopped it, and go on to the next package. The one fix left for
it is `@NullUnmarked`, which only the user can approve.

## 4. Commit each package

One commit per package, after step 3 verifies: stage the package's files, its
tests among them (and any fix in a marked caller), and check with
`git diff --cached --name-only` that only `.java` files are in it. Commit as
`refactor: mark <package> @NullMarked`, with the module when the build has
several. The body lists the annotations swapped, the `@Nullable`s added, the
null checks added (each is a behaviour change) and every suppression with its
reason.

## 5. When nothing is left

When `unmarked` is empty in every module, say so and offer to set
`nullAway.requireExplicitNullMarking = true`, so a new package can't slip in
unmarked. It needs the user's yes, or the request's. Put
`sterling { nullAway { requireExplicitNullMarking = true } }` in the build
script (or the convention plugin) where Sterling's other settings are, commit
it as `build: require explicit null marking` after
`java scripts/Outcomes.java stlLint` succeeds with no `NullAway` finding left,
other than old ones noted in step 1, and
`stlInfo --json` shows the setting
as `true`. A `@NullUnmarked` package, or a `@NullMarked` module, counts as
marked; a failing `[RequireExplicitNullMarking]` finding names the class that
isn't.

When `unmarked` still has packages after the batch, say how many and that
running the skill again continues with them.

## 6. Report

Finish with:

- what you ran (the scripts and tasks) and what each returned
- the packages marked, with their commits (SHA and subject), and before and
  after `nullMarked` of `total` per module
- the packages left alone, and the findings that stopped them
- with `errorProne.newCodeFrom` set, the old `NullAway` findings that remain
- every suppression (file, check, reason), every `@Nullable` added to a public
  signature, and every behaviour change
- anything about `@NullUnmarked` that the user has to decide
- when `coverage.newCodeFrom` is set in `stlInfo --json`: run
  `java scripts/Outcomes.java stlCov --continue` once, read the findings file, and
  note the changed lines without a test (the `JaCoCo` findings of
  `stlCovNewCode` with a `line`). They aren't
  fixed here; the `fix-findings` skill does that. Say that the
  annotation-only commits are not what failed
- whether `nullAway.requireExplicitNullMarking` was turned on, or is on offer
