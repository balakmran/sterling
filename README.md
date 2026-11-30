# Sterling

[![Gradle Plugin Portal](https://img.shields.io/gradle-plugin-portal/v/dev.balakmran.sterling)](https://plugins.gradle.org/plugin/dev.balakmran.sterling)
[![CI](https://github.com/balakmran/sterling/actions/workflows/ci.yml/badge.svg?event=pull_request)](https://github.com/balakmran/sterling/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/balakmran/sterling/badge)](https://scorecard.dev/viewer/?uri=github.com/balakmran/sterling)

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.

Apply one plugin, and `./gradlew build` checks formatting, finds bugs and
possible `NullPointerException`s at compile time, scans the bytecode, and
enforces test coverage:

| Tool | What it does | Sterling task |
|---|---|---|
| [google-java-format](https://github.com/google/google-java-format), via [Spotless](https://github.com/diffplug/spotless) | Formats Java sources | `stlFmt`, `stlFmtCheck` |
| [Error Prone](https://errorprone.info) | Finds common bugs at compile time | `stlLint` |
| [NullAway](https://github.com/uber/NullAway), with [JSpecify](https://jspecify.dev) annotations | Finds possible `NullPointerException`s at compile time, in code marked `@NullMarked` | `stlLint` |
| [SpotBugs](https://spotbugs.github.io) | Finds bug patterns in bytecode | `stlSec` |
| [JaCoCo](https://www.jacoco.org/jacoco/) | Measures and enforces test coverage | `stlCov` |

One setting, the [**profile**](#profiles), decides how strict all of them are. Every tool
can be switched off or tuned on its own.

## Why Sterling

- **One plugin instead of a hand-written `build-logic`.** Five tools, wired
  so that only one gate attaches to `check`, with no `afterEvaluate`, and
  compatible with the configuration cache.
- **Versions tested together.** Each Sterling release pins every tool and is
  tested on Gradle 9.0 and the latest, with Java 21 and 25. A tool upgrade
  that can fail your build arrives as a minor release, with a note saying so.
- **One gate for people and coding agents.** `stlFmt` fixes formatting, and
  `stlCheck` answers "is this ready?" the same way locally and in CI.

Spring's own `io.spring.nullability` plugin sets up Error Prone and NullAway
only. Sterling adds formatting, SpotBugs and coverage, and one profile for
all five.

> **Status: pre-1.0.** Until 1.0, a minor release may change the DSL or a
> profile default, and the [changelog](CHANGELOG.md) says when. What comes
> next is in the [roadmap](ROADMAP.md).

## Requirements

- **Java 21 or later**, for both:
  - the project's toolchain, since Error Prone runs inside javac; and
  - the JDK the Gradle daemon runs on, since google-java-format runs inside it.
    Pin it with `./gradlew updateDaemonJvm --jvm-version=21` (or 25).

  Sterling fails fast with a clear message if either is older. Java 17 isn't
  supported. A project that must ship Java 17 bytecode can still compile with
  a newer JDK and `options.release = 17`.
- **Gradle 9.0 or later.**
- **A Java project.** Android projects and modules with Kotlin sources aren't
  supported; Sterling warns when it finds one (see
  [Compatibility](docs/guide/compatibility.md#not-supported)).
- **`mavenCentral()`** in the project's repositories. Sterling downloads
  google-java-format, Error Prone, NullAway, JSpecify, SpotBugs and the JaCoCo
  agent from there, only for the tools that are on.

## Installation

<!-- x-release-please-start-version -->
```kotlin
plugins {
    java
    id("dev.balakmran.sterling") version "0.4.1"
}

repositories { mavenCentral() }
```
<!-- x-release-please-end -->

That's all most projects need. With the default `STANDARD` profile,
`./gradlew build` now runs the whole gate. Sterling never applies `java` for
you, and works whether it's applied before or after it. In a project without
`java`, the tools stay off and the `stl*` tasks have nothing to run. In a
Groovy build script, use `id 'dev.balakmran.sterling' version '...'`; the
`sterling { }` block is the same.

### First run

```bash
./gradlew stlInfo    # what Sterling will check, and how strictly
./gradlew stlFmt     # format every source once
./gradlew build      # compile, test, and run the gate
```

Adding it to a project that already has code? See
[Adopting Sterling](docs/guide/adopting.md). One that sets up Spotless,
SpotBugs or NullAway itself? See [Migrating](docs/guide/migrating.md).

### Spring Boot

Apply Sterling next to the Spring Boot plugin; nothing else is needed. Tests
rarely run the application class's `main` method, so Sterling leaves the main
class Spring Boot finds (or `springBoot { mainClass }` names) out of coverage,
along with classes compiled from generated sources. Integration test suites
count towards coverage too.

### Brownfield coverage

A service below its coverage threshold can hold new code to it without lowering
the bar: set `coverage.newCodeFrom = "origin/main"` and `stlCov` measures only the
lines changed since the merge base, naming the ones no test runs. See
[New-code coverage](docs/guide/tools.md#new-code-coverage).

### Multi-module builds

Apply Sterling in every module that has Java code, best from a convention
plugin in `build-logic`, so the version and shared settings live in one place
(see [the recipe](docs/guide/adopting.md#multi-module-builds)). Each module
gets its own `stl*` tasks and gate, can override any setting in its own
`sterling { }` block, and `./gradlew stlCheck` at the root runs them all.

## Using Sterling with a coding agent

An agent plugin adds Sterling to a project, fixes what the gate finds,
upgrades Sterling, and keeps the code an agent writes inside the gate. It
works with GitHub Copilot (CLI and VS Code), Claude Code and Codex, and you
install it once, for your user: nothing is added to your projects. Each command
below adds the `balakmran` marketplace and installs `sterling` from it.

```bash
# Claude Code
claude plugin marketplace add balakmran/agent-plugins --scope user
claude plugin install sterling@balakmran --scope user

# GitHub Copilot CLI (VS Code picks up plugins installed here)
copilot plugin marketplace add balakmran/agent-plugins
copilot plugin install sterling@balakmran

# Codex CLI
codex plugin marketplace add balakmran/agent-plugins
codex plugin add sterling@balakmran
```

In VS Code, open the Agents window, then Customizations, Plugins and
Configure Marketplaces, add `balakmran/agent-plugins`, and install Sterling
under **User**. The Codex IDE extension doesn't support plugins.

| Skill | What it does |
|---|---|
| `adopt-sterling` | Adds Sterling to a new or existing Gradle project as reviewable commits: the plugin, one reformat commit hidden from `git blame`, the old tool config removed, Error Prone's fixes applied with `stlFix`, coverage thresholds set from the measured value (or held to new code only), existing SpotBugs findings baselined when you agree, and a pre-commit hook. Stops when Gradle is below 9.0 or the JDK below 21 |
| `fix-sterling-findings` | Fixes what `stlCheck` reports, in rounds, one commit per tool, starting with `stlFix`. Suppresses only as a last resort, with a reason |
| `upgrade-sterling` | Moves a project to the Sterling version the plugin shipped with, following [the upgrade notes](docs/guide/upgrading.md) |
| `sterling-conventions` | Loads automatically while the agent writes Java in a project that applies Sterling, so the code passes the gate the first time |

Ask the agent in plain words ("add Sterling to this project") or invoke a
skill by name; in Claude Code it's `/sterling:adopt-sterling`. The skills
never push, never open pull requests and never lower a threshold, and each
ends with a report of what it ran and committed. Each applies the Sterling
version it was released with, never "latest", so keep the plugin and Sterling
in step. To update the plugin, run `claude plugin update sterling@balakmran`
(auto-update is off for third-party marketplaces), `copilot plugin update`,
`codex plugin marketplace upgrade`, or *Chat: Update Plugins* in VS Code.

## Profiles

| | `LENIENT` | `STANDARD` (default) | `STRICT` |
|---|---|---|---|
| `check` runs the gate | no | yes | yes |
| SpotBugs and coverage | off | on | on |
| Coverage: instructions, branches | off | 80%, 70% | 95%, 85% |
| Error Prone's and NullAway's errors | warnings | fail the build | fail the build |
| Compiler warnings fail the build | no | no | yes |
| NullAway's JSpecify mode | off | off | on |
| SpotBugs effort, lowest confidence reported | default, high | default, medium | max, medium |

Formatting, Error Prone and NullAway are on in every profile. Pick one with
`sterling { profile = Profile.STRICT }`, or `-Psterling.profile=strict`
without editing the build script. Every default, and every setting you can
change on its own: [Configuring Sterling](docs/guide/configuration.md).

## Tasks

All in the `sterling` group:

| Task | What it does |
|---|---|
| `stlFmt` | Formats Java sources in place. |
| `stlFix` | Applies Error Prone's fixes to the sources, then formats them. Changes code, so it can't run in the same build as the verification tasks. |
| `stlFmtCheck` | Fails if any source isn't formatted. |
| `stlLint` | Compiles every source set (main, test, and any others such as `integrationTest`) with Error Prone and NullAway. |
| `stlSec` | Runs SpotBugs on the main classes. |
| `stlCov` | Runs the tests and fails if coverage is below the thresholds, of the whole project or, with `coverage.newCodeFrom` set, of the lines changed since a git reference. |
| `stlCheck` | Runs `stlFmtCheck`, `stlLint`, `stlSec` and `stlCov`. `check` depends on it unless `attachToCheck` is off. |
| `stlInfo` | Prints Sterling's resolved settings; `--json` prints them as one line of JSON per project. |

A tool that's off makes its task do nothing. The tools' own tasks
(`spotlessApply`, `spotbugsMain`, `jacocoTestReport` and so on) keep working,
but none of them attaches itself to `check`: only `stlCheck` does.

`./gradlew stlInfo` prints Sterling's settings, after the profile, the
`sterling.profile` property and the `sterling { }` block have been applied.
Anything set through a tool's own DSL (see
[Configuring the tools directly](docs/guide/configuration.md#configuring-the-tools-directly)), such as
`spotbugs { effort = ... }` or `options.errorprone { }`, still applies but
isn't shown, except a tool version the project chose, which is marked
`(project override)`:

```
Sterling 0.4.0
Profile:              STANDARD
Gate wired to check:  yes
Daemon JVM:           25
Java toolchain:       25
Formatting:           on   (google-java-format 2.0.0 via Spotless 8.12.0)
Error Prone:          on   (2.53.0; warnings are not errors; 1 check disabled)
NullAway:             on   (0.14.4; JSpecify 1.0.1; @NullMarked code only; 3 of 7 main packages @NullMarked)
SpotBugs:             on   (4.10.5; effort default; medium confidence and up)
Coverage:             on   (JaCoCo 0.8.16; instruction >= 80%, branch >= 70%; test, integrationTest; Spring Boot main class excluded; 1 exclude)
```

## Documentation

- [Adopting Sterling](docs/guide/adopting.md): a first reformat, multi-module
  builds, git hooks, unreleased builds.
- [Migrating to Sterling](docs/guide/migrating.md): from Spring's NullAway
  snippet or a hand-written `build-logic`.
- [Upgrading Sterling](docs/guide/upgrading.md): what each release changes.
- [Configuring Sterling](docs/guide/configuration.md): profiles, the
  `sterling { }` block, every setting, and the tools' own DSLs.
- [The tools](docs/guide/tools.md): pinned versions, what an upgrade can
  change, and notes on each tool.
- [Sterling in CI](docs/guide/ci.md): pull request annotations from the
  console output, and SARIF for SpotBugs.
- [Sterling in plain Gradle](docs/guide/plain-gradle.md): what Sterling
  configures, as build scripts you can copy.
- [Compatibility](docs/guide/compatibility.md): the Gradle, Java and tool
  versions each release was tested with.
- [IDE setup](docs/guide/ide.md): IntelliJ and VS Code.
- [Security policy](SECURITY.md).
- [Roadmap](ROADMAP.md) and [changelog](CHANGELOG.md).
- [Contributing](CONTRIBUTING.md): building and testing Sterling.

## License

[Apache License 2.0](LICENSE)
