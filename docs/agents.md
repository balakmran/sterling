# Using Sterling with a coding agent

An agent plugin adds Sterling to a project, fixes what the gate finds and
vulnerable dependencies, upgrades Sterling, and keeps the code an agent writes
inside the gate. It works with GitHub Copilot (CLI and VS Code), Claude Code
and Codex, and you install it once, for your user: nothing is added to your
projects.

## Installing the plugin

Each pair of commands adds the `balakmran` marketplace and installs `sterling`
from it.

```bash
# Claude Code
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran

# GitHub Copilot CLI (VS Code picks up plugins installed here)
copilot plugin marketplace add balakmran/agent-plugins
copilot plugin install sterling@balakmran

# Codex CLI
codex plugin marketplace add balakmran/agent-plugins
codex plugin add sterling@balakmran
```

In VS Code, enable the `chat.plugins.enabled` setting, open the Agents window,
then Customizations, Plugins and Configure Marketplaces, add
`balakmran/agent-plugins`, and install Sterling under **User**. The Codex IDE extension doesn't support plugins.

## What each skill does

| Skill | What it does |
|---|---|
| `adopt` | Adds Sterling to a new or existing Gradle project as reviewable commits: the plugin, one reformat commit hidden from `git blame`, the old tool config removed, Error Prone's fixes applied with `stlFix`, coverage thresholds set from the measured value (or held to new code only), existing SpotBugs findings baselined when you agree, and a pre-commit hook. Stops when Gradle is below 9.0 or the JDK below 21 |
| `fix-findings` | Fixes what `stlCheck` reports, in rounds, one commit per tool, starting with `stlFix`. Suppresses only as a last resort, with a reason |
| `fix-cves` | Finds dependencies with known vulnerabilities and bumps them one at a time, one commit for each that passes `stlCheck`. A bump that breaks the app, or a major one, is undone and reported with what it needs. See [Fixing vulnerable dependencies](vulnerabilities.md) |
| `null-mark-packages` | Marks a batch of up to five unmarked packages `@NullMarked`, leaf packages first, one commit each: swaps legacy `@Nullable` annotations for JSpecify's, keeps Bean Validation's `@NotNull`, and fixes what NullAway then reports. Offers `nullAway.requireExplicitNullMarking` once none are left |
| `upgrade` | Moves a project to the Sterling version the plugin shipped with, following [the upgrade notes](upgrading.md) |
| `conventions` | Loads automatically while the agent writes Java in a project that applies Sterling, so the code passes the gate the first time |

## Using the skills

Ask the agent in plain words ("add Sterling to this project") or invoke a
skill by name; in Claude Code it's `/sterling:adopt`. The skills
never push, never open pull requests and never lower a threshold, and each
ends with a report of what it ran and committed.

`fix-findings` and `null-mark-packages` read each module's
[findings file](tools.md#the-findings-file), which Sterling writes from 0.7.0,
rather than Gradle's console. On a project with an older Sterling they stop and
point to `upgrade`. In a multi-module build they find every module's file
through `stlInfo --json`, as [Every module's file](tools.md#every-modules-file)
shows, and join each finding's path to its module's directory.

## Updating the plugin

Each skill applies the Sterling version it was released with, never "latest",
so keep the plugin and Sterling in step. Each agent caches the marketplace, so
refresh it, then update the plugin:

| Agent | Commands |
|---|---|
| Claude Code | `claude plugin marketplace update balakmran`, then `claude plugin update sterling@balakmran`, then restart Claude Code. Auto-update is off for third-party marketplaces unless you turn it on under Marketplaces in `/plugin`. |
| Copilot CLI | `copilot plugin marketplace update balakmran`, then `copilot plugin update sterling` |
| VS Code | **Plugins** > **Check for and Apply Updates**, or the *Chat: Update Plugins* command |
| Codex CLI | `codex plugin marketplace upgrade balakmran` (it also reinstalls installed plugins from the marketplace) |
