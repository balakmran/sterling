# Sterling agent plugin

This plugin gives your coding agent skills to add
[Sterling](https://github.com/balakmran/sterling) to a project, fix its
findings, bump vulnerable dependencies, upgrade Sterling, and write Java that
passes the gate.

Sterling is one code-quality gate for Java 21+ Gradle builds:
google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo,
at versions tested together, run by `stlCheck` and tuned by one profile.

The plugin works with GitHub Copilot (CLI and VS Code), Claude Code, and Codex.
You install it once for your user, from the `balakmran` marketplace, and it adds
nothing to the projects you work on. See
[Using Sterling with a coding agent](https://balakmran.github.io/sterling/agents/)
for the install command for each agent.

## Install

```bash
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran
```

For the other agents, see
[Using Sterling with a coding agent](https://balakmran.github.io/sterling/agents/).

## Requirements

The skills' helper scripts are written in Bash. On Windows, run the agent from
Git Bash, or from inside WSL with the project and its JDK there too. An agent
working in PowerShell must run the scripts with Git's `bin\bash.exe`, not with
`C:\Windows\System32\bash.exe`, which starts WSL without your Windows JDK and
Gradle settings. The scripts are tested only on Linux and macOS.

## Skills

| Skill | Use it to |
|---|---|
| `adopt` | Add Sterling to a new or existing Gradle project as a short series of reviewable commits. They add the plugin, reformat the code in one commit hidden from `git blame`, remove the old tool config, apply Error Prone's fixes with `stlFix`, set coverage thresholds from the measured value (or for new code only), baseline existing SpotBugs findings if you agree, and add a pre-commit hook. The skill stops when Gradle is below 9.0 or the JDK is below 21. |
| `fix-findings` | Fix what `stlCheck` reports, in rounds, with one commit per tool. It applies Error Prone's automatic fixes with `stlFix` first, then works through Error Prone and NullAway errors, SpotBugs findings, coverage below the threshold, and formatting. It suppresses a finding only as a last resort, with a reason. |
| `fix-cves` | Find dependencies with known vulnerabilities in OSV's public database, and bump them one at a time, with one commit for each bump that passes `stlCheck`. It undoes a major bump, or one that breaks the app, and reports it as an upgrade path. You can also just check for vulnerabilities, which changes nothing and doesn't need Sterling. |
| `null-mark-packages` | Mark the unmarked main packages `@NullMarked`, leaf packages first, up to five per run with one commit each. It replaces legacy nullness annotations with JSpecify's `@Nullable`, keeps Bean Validation's `@NotNull`, and fixes NullAway's findings. Once no packages are left, it offers to turn on `nullAway.requireExplicitNullMarking`. It never adds `@NullUnmarked` unless you ask. |
| `upgrade` | Move a project to the Sterling version this plugin was released with, following the upgrade notes. It makes a separate reformat commit only when `stlFmtCheck` fails after the bump. |
| `conventions` | Write Java that passes the gate the first time. The agent uses it whenever it edits Java in a project that applies Sterling. |

The plugin has the same version as the Sterling release it ships with, and each
skill records that version in `metadata.sterling-version`. The skills never
push, open pull requests, or lower a threshold, and each one ends with a report
of what it ran and committed. `fix-findings` and `null-mark-packages` need the
findings file that Sterling writes since 0.7.0. On an older Sterling, they stop
and point to `upgrade`.
