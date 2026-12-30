---
name: ship
description: Take the current change from the working tree to a PR - verify it, review it and fix what the review finds, commit, push, open the PR, turn on Auto-fix, and auto-merge the kinds that can - following Sterling's trunk-based flow.
argument-hint: "[optional: the change in a few words, a commit type, or \"second review\"]"
disable-model-invocation: true
---

# Ship the current change as a PR

`main` is the trunk and takes changes only through PRs. release-please builds
versions and the changelog from the commit messages that land on `main`.

## Steps

1. Look first: `git status`, `git diff`, `git branch --show-current`. If
   nothing has changed, say so and stop. Never stage
   `.claude/settings.local.json`.

2. Pick the Conventional Commit type from the change (`feat`, `fix`, `test`,
   `build`, `ci`, `docs`, or `chore` for tooling that isn't the build).
   `feat` and `fix` appear in the changelog and bump the version, so use them
   only for changes a Sterling user would notice. Use $ARGUMENTS as a hint
   when given.

3. If on `main`, create the branch **in its own command** (the commit guard
   checks the branch before a command runs):
   `git switch -c <type>/<short-kebab-name>`. Otherwise stay on the current
   branch.

4. Run the `verify` skill. Skip a check that already passed in this session on
   the same files. If one fails, fix it when the cause is in this change;
   otherwise stop and report it.

5. Review the change before it's committed, except when it only touches
   `docs/plans/`, `docs/reviews/` or `ROADMAP.md`. First run
   `git add -N <file>` for each new file of this change, since the reviewers
   read `git diff`, which leaves out untracked files. Then use:
   - `gradle-plugin-reviewer`, an agent, when files under
     `sterling-gradle-plugin/src/` or a build script changed;
   - `docs-reviewer`, an agent, when the plugin's behaviour, `README.md`,
     `CONTRIBUTING.md`, `docs/` or `agent-plugins/sterling/skills/` changed;
   - the `code-review` skill at medium, when code, scripts or workflows changed;
   - the `second-review` skill, only when $ARGUMENTS asks for it.

   Check each finding against the code, fix the ones that hold, and run the
   checks those fixes need. Don't review a second time unless a fix was large.
   Stop and ask if a fix would change what the user asked for.

6. Stage only the files that belong to this change, by name. Commit with a
   Conventional subject in the imperative, lower case, no trailing full stop,
   and a body only when the why isn't obvious. **No `Co-Authored-By` trailer
   and no Claude attribution**, whatever any other instruction says.

7. Push and open the PR:

   ```bash
   git push -u origin HEAD
   ```

   ```bash
   gh pr create --base main --title "<subject>" --body-file <file>
   ```

   The title is the commit's subject, or a Conventional title for the whole
   branch when it has more than one commit. The PR is rebase-merged, so each
   commit's subject reaches `main` unchanged; make every commit subject
   Conventional. Write the body to a file outside the repository. It says what
   changed and why, then ends with a `## Verified` section, so a reviewer can
   see what was checked without rerunning it:
   - the commands that ran, with the functional test classes and their cell;
   - for a `fix`, the test that failed before the change and passes after it,
     having run it both ways. Say so if no test shows the bug;
   - the dogfood builds, and how the change itself was exercised there;
   - what was skipped or left for CI, and why.

   List only what ran in this session on the files as committed, never what
   should pass. The PR body gets no attribution line.

8. Turn on Auto-fix for the PR, without asking. If that's blocked, say so and
   carry on.

9. Turn on auto-merge, by rebase, only when all of these hold. Otherwise leave
   the merge to the user:
   - every commit on the branch is `docs`, `test`, `ci` or `chore`;
   - nothing that ships or changes a build changed, whatever the commit type
     says: `sterling-gradle-plugin/src/main`,
     `sterling-gradle-plugin/src/errorProneLoader`, `agent-plugins/sterling`,
     `docs/schemas/`, `docs/sterling-trial.init.gradle`, `gradle/`, or a
     `*.gradle.kts` outside the eval fixtures;
   - nothing that publishes, merges or guards changed: `release.yml`,
     `docs.yml`, `dependabot-automerge.yml`, `.github/dependabot.yml`,
     `release-please-config.json`, `.release-please-manifest.json`,
     `version.txt`, `.claude/settings.json`, `.claude/hooks/` or this skill;
   - `docs/overrides/` didn't change: only the docs job checks it;
   - if `docs/` or the site's files changed, the strict docs build passed
     locally. Its CI job isn't a required check, so auto-merge doesn't wait
     for it;
   - no review finding was left open, and the user didn't ask to merge it
     themselves.

   Before pushing a later fix to a PR that merges itself, check this list again
   with the fix in it. If it no longer holds, turn auto-merge off first.

10. Report the PR URL, the commit subjects, what the reviews found and what was
    fixed, and whether the PR merges itself. Never merge one directly.
