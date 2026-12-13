# Sterling agent plugin

Skills that let a coding agent add
[Sterling](https://github.com/balakmran/sterling) to a project, fix what the
gate finds and vulnerable dependencies, upgrade Sterling, and keep the Java it
writes inside the gate.
Sterling is one code-quality gate for Java 21+ Gradle builds:
google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo,
at versions tested together, run by `stlCheck` and tuned by one profile.

The plugin works with GitHub Copilot (CLI and VS Code), Claude Code and Codex.
Install it once, for your user, from the `balakmran` marketplace; nothing is
added to the projects you work on. See
[Using Sterling with a coding agent](https://balakmran.github.io/sterling/agents/)
for the install command for each agent.

## Install

```bash
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran
```

Other agents are in
[Using Sterling with a coding agent](https://balakmran.github.io/sterling/agents/).

## Requirements

The skills' helper scripts are Bash. On Windows, run the agent from Git Bash or
WSL; Sterling's own tests of the scripts run on Linux and macOS only.

## Skills

| Skill | Use it to |
|---|---|
| `adopt` | Add Sterling to a new or existing Gradle project as a short series of reviewable commits: the plugin, one reformat commit hidden from `git blame`, the old tool config removed, Error Prone's fixes applied with `stlFix`, coverage thresholds set from the measured value (or held to new code only), existing SpotBugs findings baselined when you agree, and a pre-commit hook. Stops when Gradle is below 9.0 or the JDK is below 21. |
| `fix-findings` | Fix what `stlCheck` reports, in rounds, one commit per tool: Error Prone's automatic fixes with `stlFix` first, then Error Prone and NullAway errors, SpotBugs findings, coverage below the threshold, then formatting. Suppresses only as a last resort, with a reason. |
| `fix-cves` | Find dependencies with known vulnerabilities in OSV's public database, and bump them one at a time, one commit for each that passes `stlCheck`. A bump that breaks the app, or a major one, is undone and reported as an upgrade path. Checking alone changes nothing and doesn't need Sterling. |
| `null-mark-packages` | Mark the unmarked main packages `@NullMarked`, a leaf-first batch of up to five per run with one commit each: legacy nullness annotations swapped for JSpecify's `@Nullable`, Bean Validation's `@NotNull` kept, NullAway's findings fixed, and `nullAway.requireExplicitNullMarking` offered once none are left. Never adds `@NullUnmarked` unasked. |
| `upgrade` | Move a project to the Sterling version this plugin was released with, following the upgrade notes, with a separate reformat commit only when `stlFmtCheck` fails after the bump. |
| `conventions` | Write Java that passes the gate the first time. The agent uses it whenever it edits Java in a project that applies Sterling. |

Each skill carries the Sterling version it was released with, in
`metadata.sterling-version`, and the plugin's version is always Sterling's.
The skills never push, never open pull requests and never lower a threshold;
each ends with a report of what it ran and committed. `fix-findings` and
`null-mark-packages` read the findings file Sterling writes from 0.7.0; on an
older Sterling they stop and point to `upgrade`.
