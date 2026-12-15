# Fixing vulnerable dependencies

A scanner tells you which dependencies have a known vulnerability. You still
have to work out which version fixes it, where that version is set, and whether
your app still works after the bump. From 0.10.0, the [agent
plugin](agents.md)'s `fix-cves` skill does that work and uses `stlCheck` to test
each bump.

## Running it

With the [agent plugin installed](agents.md#installing-the-plugin), ask in plain
words from your project:

> Fix this project's vulnerable dependencies.

In Claude Code you can also run `/sterling:fix-cves`. The skill shows you its
plan and waits for your approval before it changes anything. If you only want
the list, ask for that:

> Check this project's dependencies for CVEs. Don't change anything.

Checking works in any Java build on Gradle 9.0 or later. Fixing needs Sterling,
a clean working tree, and a passing `stlCheck`. If the gate already fails, the
skill can't tell whether a bump broke something, so it stops and points to
`fix-findings`.

## What it does

1. It **scans** every version your build resolves for running and testing, using
   [OSV's](https://osv.dev) public database of advisories.
2. It **plans one change per version**, not one per advisory. In a Spring Boot
   service, a newer patch release of Boot fixes most findings. If a library
   comes in through another one, the skill bumps the parent.
3. It **tries one bump at a time**, running `stlCheck` and then a new scan. If
   no test runs the code that uses a library, the skill runs that code on both
   versions.
4. It **commits each bump that works** and lists the CVEs it clears. It undoes
   anything else and reports what that bump needs.

The skill commits only minor and patch releases. It tries a major release too,
but always undoes and reports it, even when the gate passes, because major
releases announce breaking changes. It never edits your code or tests, lowers a
threshold, adds a suppression, pushes, or opens a pull request.

## What a run looks like

This is a shortened example from a real run on a small Spring Boot service with
five outdated versions. The skill committed two bumps on a new branch:

| Change | Advisories cleared |
|---|---|
| Spring Boot 4.1.0 → 4.1.3 | 20, in Tomcat, Jackson, Spring MVC, Spring Web, and Log4j |
| commons-text 1.9 → 1.10.0 | 1: CVE-2022-42889 (critical) |

The other three need a code change, so the skill reported each one as an upgrade
path:

| Library | What happened | What it needs |
|---|---|---|
| xstream 1.4.17 → 1.4.21, a patch release | The gate passed, but XML import failed with `ForbiddenClassException` | `xstream.allowTypes(...)` for the project's own class, and a test |
| snakeyaml 1.33 → 2.0, a major release | `YamlImport.java` no longer compiled | A `LoaderOptions` argument |
| commons-lang 2.6 | No fixed version exists | Its successor, `commons-lang3`, and a new import |

If you approve an upgrade path, the agent makes that change too.

## What a passing gate proves

A passing `stlCheck` only tells you about the code your tests run. The `xstream`
bump above shows the limit: it was a patch release that compiled and passed
every check, but it broke the app because no test ran that code.

For that reason, the skill never calls a bump safe. Its report lists the code
that uses a bumped library and isn't run by any test, along with skipped tests,
such as those that need Docker. Read that list before you merge. Better
[coverage](coverage.md) makes it shorter. When coverage is off, as in `LENIENT`,
the skill can't tell what your tests run, so it lists every file that uses the
library.

A finding means the version you use is affected. It doesn't mean your app can be
attacked through it. The advisories don't tell you that, and neither does the
skill.

## What is scanned

The scan covers the runtime classpath of every source set in each Java module
(main, test, and any others, such as integration tests), including transitive
dependencies. It doesn't cover annotation processors, `compileOnly`
dependencies, the build's Gradle plugins, or anything outside Gradle, such as a
`package.json` or a Docker image.

- The scan fails if a version can't be resolved or the build has no Java module.
  A module without the `java` plugin, such as an Android one, is listed as not
  scanned. An incomplete scan is never reported as clean.
- Suggested versions come from what your repositories list, for the Java variant
  you use. A project on Guava's `-jre` isn't sent to `-android`.
- A suggested version is one your repositories serve. The scan downloads it as a
  build would, and skips a release that is refused, such as one a repository
  firewall has quarantined. The report lists those releases for your repository
  team, with the advisories each would clear.
- Advisory ids that your build files, version catalogs or `SECURITY.md` mention
  are listed when OSV's database doesn't have them. A suggested version may
  still be affected by those.
- Renamed libraries are listed separately. Some old names, such as
  `mysql:mysql-connector-java` 8.0.33, only point to a new one and contain no
  code. Other scanners flag them, but this one doesn't count them as vulnerable.

## What leaves your machine

The scan downloads OSV's Maven database, about 11 MB, and matches versions on
your machine. It doesn't send your dependencies, or anything else about the
project, to OSV. The file is kept in the root project's `build/sterling-agent/`
and downloaded again only when it has changed. Versions and libraries are looked
up in the repositories your build already uses.

Your coding agent is separate. It sends what it reads to its provider, as it
always does, and it may open a library's release notes to find out what changed.

If you don't have internet access, set the `STERLING_OSV_DATABASE` environment
variable to a copy of [the
database](https://osv-vulnerabilities.storage.googleapis.com/Maven/all.zip), or
to the URL of a mirror. The report includes the date of the newest advisory in
the database.

## Behind a proxy

The database is downloaded by Gradle's JVM, which reads neither the
`HTTPS_PROXY` variable nor the proxy settings of Windows or macOS. If your
network needs a proxy, set it in `~/.gradle/gradle.properties`, and keep your
own repositories off it:

```properties
systemProp.https.proxyHost=proxy.example.com
systemProp.https.proxyPort=8080
systemProp.http.nonProxyHosts=nexus.example.com|localhost
```

`http.nonProxyHosts` applies to HTTPS too. When the download can't connect and
no proxy is set, the scan's message names the first two settings.

## On Windows

The skill's scripts need Bash. Git for Windows has it, but its default install
puts only `Git\cmd` on the `PATH`, so an agent working in PowerShell may not
find `bash`, or may find `C:\Windows\System32\bash.exe`, which is WSL's and runs
Linux with its own JDK and Gradle settings. The skill tells the agent to run the
scripts with Git's own `bin\bash.exe`, usually
`C:\Program Files\Git\bin\bash.exe`, and the wrapper as `.\gradlew.bat`.

## Using it with Dependabot or Renovate

Keep the tool that watches your repository. The skill runs only when you ask, so
it won't tell you about an advisory published tonight. Dependabot, Renovate, or
`osv-scanner` in CI will. Use the skill for alerts that need more than a simple
bump, or to clear a backlog in one sitting.

None of this is part of `stlCheck`, and it won't be, because an advisory
published overnight would fail a build with no code changes. [Design
principles](principles.md#the-gate-is-deterministic) explains why that matters.
