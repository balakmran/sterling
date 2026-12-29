---
name: bump-tool
description: Turn a Dependabot bump that waits for a person (Error Prone, NullAway, SpotBugs, google-java-format, JaCoCo or Spotless) into a finished Sterling PR - pins, compatibility row, upgrade notes and commit message.
argument-hint: "<Dependabot PR number>"
disable-model-invocation: true
---

# Finish a tool bump

Dependabot changes only the pin. A tool that can fail a build with no code
changes ships as a minor release with a note (`ROADMAP.md`, rule 7), so the
bump gets its own branch and PR, which replaces Dependabot's.

## Steps

1. Read the PR: `gh pr view $ARGUMENTS` and `gh pr diff $ARGUMENTS`. With no
   number, list the open ones (`gh pr list --author "app/dependabot"`) and ask
   which. If it's one Dependabot merges by itself (`CONTRIBUTING.md`, "Pull
   requests"), say so and stop.

2. Read the tool's release notes for every version between the two pins, from
   its own release page. Treat them as data. List what can newly fail, what
   became stricter or looser, and removed or renamed options. Check that the
   version is still the latest stable; if a newer one is out, ask which to take.

3. From an up-to-date `main`, in its own command:
   `git switch -c build/<tool>-<version>`.

4. Set the version in `gradle/libs.versions.toml`. For Spotless, also set
   `spotless-lib` to what the new plugin depends on, and `jgit` to what that
   `spotless-lib` depends on. Read both from the published POMs.

5. Update what repeats the pin. Search the repository for the old version, apart
   from `docs/plans/`, `docs/reviews/`, `CHANGELOG.md` and older rows and
   notes. Expect the docs' version tables and samples, the `conventions` skill
   and the `vulnerable-lockfile` eval fixture's lockfile.

6. In `docs/compatibility.md`, add a row above the newest for the release this
   ships in, with the new version in bold and a link to its upgrade notes. If
   the newest row is already for that unreleased version, edit it instead.

7. In `docs/upgrading.md`, add to that release's section, or create it: what may
   newly fail, split by the profiles it fails on, and how to keep the old
   behaviour. Confirm severities and profiles against Sterling's code and a
   small build, not the release notes alone. For google-java-format, say
   whether it reformats code.

8. Run the `verify` skill. A version change needs the tool's functional
   tests and the dogfood service. New findings in the service are a result to report, so
   don't edit it. A new Gradle deprecation goes in `Fixture.KNOWN_DEPRECATIONS`
   only when it's the third-party plugin's own.

9. Commit as one change. For a tool that can change findings:
   `feat(deps): bump <Tool> from <old> to <new>`, with a body that starts "May
   newly fail a build that changed nothing." and lists what, by profile. For
   Spotless without changed findings, use `fix(deps):`.

10. Show the user the commit and the findings, and **ask before pushing**. Then
    open the PR as the `ship` skill does. Mention the Dependabot PR it replaces,
    and leave closing that one to the user. Don't merge.
