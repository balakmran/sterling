# Fixing vulnerable dependencies

A scanner tells you which dependencies have a known vulnerability. The work is
what comes next: which version fixes it, whose version line has to change, and
whether your app still works on it. From 0.10.0, the [agent plugin](agents.md)'s
`fix-cves` skill does that, with `stlCheck` as the test of each bump.

## Running it

With the [agent plugin installed](agents.md#installing-the-plugin), ask in plain
words, in your project:

> Fix this project's vulnerable dependencies.

In Claude Code you can also name the skill, `/sterling:fix-cves`. It shows its
plan and waits for your yes before it changes anything. To get only the list,
ask for that:

> Check this project's dependencies for CVEs. Don't change anything.

Checking works in any Java build on Gradle 9.0 or later. Fixing needs Sterling,
a clean working tree and a passing `stlCheck`: if the gate already fails, the
skill can't tell whether a bump broke something, so it stops and points to
`fix-findings`.

## What it does

1. **Scans** every version your build resolves for running and testing against
   [OSV's](https://osv.dev) public database of advisories.
2. **Plans one line per version to change,** not one per advisory. Most findings
   in a Spring Boot service are fixed by a newer patch release of Boot itself.
   A library that comes in through another one is fixed by bumping its parent.
3. **Tries one bump at a time:** `stlCheck`, then a new scan. Where no test runs
   the code that uses a library, it runs that code on both versions.
4. **Commits each bump that holds,** naming the CVEs it clears. Anything else is
   undone and reported with what it needs.

It commits only minor and patch releases. A major one is tried, undone and
reported even when the gate passes, since a major release announces breaking
changes. It never edits your code or tests, lowers a threshold, adds a
suppression, pushes, or opens a pull request.

## What a run looks like

This is from a real run on a small Spring Boot service with five outdated
versions, shortened. Two bumps were committed on a new branch:

| Change | Advisories cleared |
|---|---|
| Spring Boot 4.1.0 → 4.1.3 | 20, in Tomcat, Jackson, Spring MVC, Spring Web and Log4j |
| commons-text 1.9 → 1.10.0 | 1: CVE-2022-42889 (critical) |

The other three need a change to the code, so each was reported as an upgrade
path:

| Library | What happened | What it needs |
|---|---|---|
| xstream 1.4.17 → 1.4.21, a patch release | The gate passed, but XML import failed with `ForbiddenClassException` | `xstream.allowTypes(...)` for the project's own class, and a test |
| snakeyaml 1.33 → 2.0, a major release | `YamlImport.java` no longer compiled | A `LoaderOptions` argument |
| commons-lang 2.6 | No fixed version exists | Its successor, `commons-lang3`, and a new import |

Say yes to an upgrade path and the agent makes that change too.

## What a passing gate proves

`stlCheck` proves what your tests exercise, and nothing more. The `xstream` bump
above is the case to remember: a patch release that compiled, passed every check,
and broke the app, because no test ran that code.

So the skill never calls a bump safe. Its report lists the code that uses a bumped
library and that no test runs, and the tests that were skipped, such as those that
need Docker. Read that list before you merge. The better your
[coverage](coverage.md), the shorter it is. With coverage off, as at `LENIENT`,
nothing says what your tests run, so every file that uses the library is listed.

A finding means the version you use is affected. It doesn't mean your app can be
attacked through it: the advisories don't say that, and neither does the skill.

## What is scanned

- **Scanned:** the runtime classpath of every source set in each Java module (main,
  test, and any others, such as integration tests), with everything those bring in.
- **Not scanned:** annotation processors, `compileOnly` dependencies, the build's
  own Gradle plugins, and anything outside Gradle, such as a `package.json` or a
  Docker image.
- **A version that can't be resolved fails the scan,** and so does a build with no
  Java module. A module without the `java` plugin, such as an Android one, is listed
  as not scanned. A scan that isn't complete is never reported as clean.
- **Suggested versions are real ones.** They come from what your repositories list, for
  the Java variant you use: a project on Guava's `-jre` isn't sent to `-android`.
- **Renamed libraries are listed apart.** Some old names, such as
  `mysql:mysql-connector-java` 8.0.33, only point to a new one and contain no
  code. Other scanners flag them; here they aren't counted as vulnerable.

## What leaves your machine

The scan downloads OSV's Maven database, about 11 MB, and matches versions on your
machine. It doesn't send your dependencies, or anything else about the project,
to OSV. The file is kept in the root project's `build/sterling-agent/` and
downloaded again only when it has changed. Versions and libraries are looked up in the
repositories your build already uses.

Your coding agent is separate: it sends what it reads to its own provider, as it
always does, and may open a library's release notes to find out what changed.

Without access to the internet, set the `STERLING_OSV_DATABASE` environment variable
to a copy of
[the database](https://osv-vulnerabilities.storage.googleapis.com/Maven/all.zip),
or to the URL of a mirror of it. The report gives the date of the newest advisory
it had.

## Beside Dependabot or Renovate

Keep the tool that watches your repository. The skill runs when you ask, so it
won't tell you about an advisory published tonight; Dependabot, Renovate or
`osv-scanner` in CI will. Use the skill for the alerts that aren't a simple bump,
or to clear a backlog in one sitting.

None of this is part of `stlCheck`, and it won't be: an advisory published
overnight would fail a build that changed nothing. [Design
principles](principles.md#the-gate-is-deterministic) says why that matters.
