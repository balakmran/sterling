---
name: release-prep
description: Prepare Sterling's open release PR for merging - its CI's test matrix, latest JDK and next Gradle, dogfooding, the versions release-please can't set, and the "Can change findings" section. Never merges, tags or publishes.
argument-hint: "[optional: the version, such as 0.14.0]"
disable-model-invocation: true
---

# Prepare a release PR

`CONTRIBUTING.md` ("Releasing") is the checklist and wins over this file. Read
it first. This skill does its steps 2 to 4 and drafts the changelog section
from step 1. The user does the rest: starting `release.yml`, merging, and the
marketplace PR.

## Steps

1. Find the PR: `gh pr list --label "autorelease: pending"`. With none, stop
   and give the user the command that opens it:
   `gh workflow run release.yml --ref main`. If $ARGUMENTS names a version that
   isn't the PR's, stop and say so.

2. With a clean tree (untracked plans are fine), check out its branch with
   `gh pr checkout <number>`. If `main` has commits the PR lacks that belong
   in the changelog, stop: the workflow has to run again first, and it rebuilds
   the PR, dropping commits pushed to its branch.

3. Check the PR's CI with `gh pr checks <number>`. It runs the build and all
   four functional-test cells. `Build` can fail until step 6's versions and
   docs are in; any other failure stops here.

   Then test, one run at a time and in the background, capping parallelism with
   `-Psterling.test.parallelism` if memory is short: the latest JDK and the next
   Gradle, with the values `CONTRIBUTING.md` asks for. Look up the current release candidate or nightly at
   <https://services.gradle.org/versions/>; don't guess it. If the JDK isn't
   installed, say so and go on; don't install it. A failure here blocks the
   release only if it's a regression in a supported cell.

4. Dogfood as `CLAUDE.md` describes ("Dogfooding after a plugin change").

5. If the release changes a skill
   (`git diff --name-only <last tag>...HEAD -- agent-plugins/sterling/skills`,
   ignoring version lines), name the evals that cover it from
   `agent-plugins/evals/README.md`. They cost tokens, so ask before running
   them.

6. Make the updates `CONTRIBUTING.md` lists under step 4 of "Releasing". Then
   look for what it missed: search `README.md`, `docs/` (not `docs/plans/` or
   `docs/reviews/`) and `agent-plugins/evals/` for the previous version. Leave
   history alone, such as upgrade headings and older compatibility rows. Take
   sample output from a real run; never edit it to what it should say.

7. Check `docs/upgrading.md` has a section for this release if a user can notice
   any change in it. Then write the changelog's "⚠ Can change findings" section,
   in the shape of the previous releases': what may newly fail and on which
   profiles, whether coverage can move, and a link to the upgrade notes. If
   nothing can change, say that. Base it on the commits since the last tag and
   the tool pins that moved, not on their subjects alone.

8. Run `./gradlew build` again and the strict docs build
   (`uv run --locked zensical build --clean --strict`).

9. Commit in two: `docs:` for steps 6 and 7's versions and docs, then `docs:`
   for the changelog section. Show the user the diff and the section, and
   **ask before pushing**. After the push, check that CI passes on the new
   commit, and add the same section to the PR's body
   with `gh pr edit --body-file`, keeping the rest of the body as it is:
   release-please reads it to make the release.

10. Report a table of each check, pass, fail or skipped with the reason, and
    the steps left for the user. Don't merge or run `release.yml`.
