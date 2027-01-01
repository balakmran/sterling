# Using Sterling with a coding agent

Sterling's agent plugin can add Sterling to a project, fix what the gate finds,
bump vulnerable dependencies, and upgrade Sterling. It also helps an agent write
code that passes the gate. It works with GitHub Copilot (CLI and VS Code),
Claude Code, and Codex. You install it once for your user, and it adds nothing
to your projects.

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

In VS Code, enable the `chat.plugins.enabled` setting and open the Agents
window. Go to Customizations, Plugins, and then Configure Marketplaces, add
`balakmran/agent-plugins`, and install Sterling under **User**. The Codex IDE
extension doesn't support plugins.

The skills' scripts are Java source files that the agent runs with `java`, so
they need JDK 17 or later on the `PATH` and nothing else. They work the same in
Bash, zsh, PowerShell and cmd, so an agent on Windows needs neither Git Bash nor
WSL. Gradle itself still needs JDK 21 or later.

## What each skill does

| Skill | What it does |
|---|---|
| `adopt` | Adds Sterling to a new or existing Gradle project as reviewable commits. It adds the plugin, makes one reformat commit that `git blame` skips, removes the old tool config, and applies Error Prone's fixes with `stlFix`. It then sets coverage thresholds from the measured value (or applies them to new code only), gates only new code or baselines existing SpotBugs findings if you agree, and adds a pre-commit hook. It stops if Gradle is older than 9.0 or the JDK is older than 21 |
| `fix-findings` | Fixes what `stlCheck` reports, in rounds, with one commit per tool, starting with `stlFix`. When a `newCodeFrom` is set, it skips `stlFix`, which would turn old lines into new ones, and fixes only the findings on new code unless you ask for the rest. It suppresses a finding only as a last resort, with a reason |
| `fix-cves` | Finds dependencies with known vulnerabilities and bumps them one at a time, with one commit for each bump that passes `stlCheck`. If a bump breaks the app, or is a major release, the skill undoes it and reports what it needs. See [Fixing vulnerable dependencies](vulnerabilities.md) |
| `null-mark-packages` | Marks up to five unmarked packages `@NullMarked` per run, leaf packages first, with one commit each. It replaces legacy `@Nullable` annotations with JSpecify's, keeps Bean Validation's `@NotNull`, and fixes what NullAway then reports. When no unmarked packages are left, it offers to set `nullAway.requireExplicitNullMarking` |
| `upgrade` | Moves a project to the Sterling version the plugin shipped with, following [the upgrade notes](upgrading.md) |
| `conventions` | Loads automatically while the agent writes Java in a project that applies Sterling, so the code passes the gate the first time |

## Using the skills

Ask the agent in plain words ("add Sterling to this project") or invoke a skill
by name, such as `/sterling:adopt` in Claude Code. The skills never push, open
pull requests, or lower a threshold. Each one ends with a report of what it ran
and committed.

`fix-findings` and `null-mark-packages` read each module's [findings
file](tools.md#the-findings-file) instead of Gradle's console output. Sterling
has written that file since 0.7.0, so on a project with an older version the two
skills stop and point to `upgrade`. In a multi-module build they find every
module's file through `stlInfo --json`, as described in [Every module's
file](tools.md#every-modules-file), and join each finding's path to its module's
directory.

## Updating the plugin

Each skill applies the Sterling version it was released with, never "latest", so
keep the plugin and Sterling in step. Agents cache the marketplace, so refresh
it before you update the plugin:

| Agent | Commands |
|---|---|
| Claude Code | `claude plugin marketplace update balakmran`, then `claude plugin update sterling@balakmran`, then restart Claude Code. Auto-update is off for third-party marketplaces unless you turn it on under Marketplaces in `/plugin` |
| Copilot CLI | `copilot plugin marketplace update balakmran`, then `copilot plugin update sterling` |
| VS Code | **Plugins** > **Check for and Apply Updates**, or the *Chat: Update Plugins* command |
| Codex CLI | `codex plugin marketplace upgrade balakmran` (it also reinstalls installed plugins from the marketplace) |

## Giving an agent these docs

Every page on the site has a Markdown copy. To paste one into a chat, use the
**Copy as Markdown** button at the top of the page. For an agent that can fetch
URLs, point it at one of these:

- <https://balakmran.github.io/sterling/llms.txt> lists every page with what it
  covers, and links to the copies.
- <https://balakmran.github.io/sterling/llms-full.txt> has the whole guide in
  one file.
