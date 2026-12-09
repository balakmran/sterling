# Sterling

![Sterling: one code-quality gate for Java. Gradle plugin.](assets/banner.png)

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.

<!-- x-release-please-start-version -->
```kotlin
plugins {
    java
    id("dev.balakmran.sterling") version "0.7.0"
}

repositories { mavenCentral() }
```
<!-- x-release-please-end -->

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

One setting, the [**profile**](configuration.md#profile-defaults), decides how strict all of them are. Every tool
can be switched off or tuned on its own.

## Why Sterling

- **One plugin instead of a hand-written `build-logic`.** Five tools, wired
  so that only one gate attaches to `check`, with no `afterEvaluate`, and
  compatible with the configuration cache.
- **Versions tested together.** Each Sterling release pins every tool and is
  tested on Gradle 9.0 and the latest, with Java 21 and 25. A tool upgrade
  that can fail your build arrives as a minor release, with a note saying so.
- **One gate for people and coding agents.** `stlFmt` fixes formatting, and
  `stlCheck` answers "is this ready?" the same way locally and in CI, and
  [an agent plugin](#with-a-coding-agent) teaches agents to use them.

Spring's own `io.spring.nullability` plugin sets up Error Prone and NullAway
only. Sterling adds formatting, SpotBugs and coverage, and one profile for
all five.

> **Status: release candidate for 1.0.** No setting, profile default, Gradle
> property, task name or JSON schema is expected to change before 1.0. A
> refreshed tool pin can still bring new findings, and the
> [changelog](https://github.com/balakmran/sterling/blob/main/CHANGELOG.md) says when. What comes next is in the
> [roadmap](https://github.com/balakmran/sterling/blob/main/ROADMAP.md).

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
  [Compatibility](compatibility.md#not-supported)).
- **`mavenCentral()`** in the project's repositories. Sterling downloads
  google-java-format, Error Prone, NullAway, JSpecify, SpotBugs and the JaCoCo
  agent from there, only for the tools that are on.

## Installation

The plugin block at the top of this page is all most projects need. With the default `STANDARD` profile,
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
[Adopting Sterling](adopting.md). One that sets up Spotless,
SpotBugs or NullAway itself? See [Migrating](migrating.md).

## With a coding agent

Sterling has an agent plugin for Claude Code, GitHub Copilot and Codex. Ask
your agent to "add Sterling to this project" and it adopts Sterling as
reviewable commits. It can also fix what `stlCheck` reports, upgrade
Sterling, and write Java that passes the gate the first time. In Claude Code:

```bash
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran
```

Install it for Copilot or Codex, and see what each skill does, in
[Using Sterling with a coding agent](agents.md).

## Where next

- [A tour of Sterling](tour.md): one small project with a problem for each
  tool, what the gate reports, and an agent fixing it.
- [Adopting Sterling](adopting.md): a path for an existing codebase, a first
  reformat, multi-module builds, Spring Boot and git hooks.
- [Migrating to Sterling](migrating.md): from Spring's NullAway snippet or a
  hand-written `build-logic`.
- [Using Sterling with a coding agent](agents.md): the agent plugin, for
  Claude Code, GitHub Copilot and Codex.
- [Versions and reports](tools.md): pinned versions, console output and
  suppressing a finding, with a page each for [formatting](formatting.md),
  [Error Prone](error-prone.md), [NullAway](nullaway.md),
  [SpotBugs](spotbugs.md) and [coverage](coverage.md).
- [Configuring Sterling](configuration.md): profiles, the `sterling { }`
  block and every setting.
- [Tasks](tasks.md): what each `stl*` task does, and what `stlInfo` prints.
- [Compatibility](compatibility.md), [Upgrading Sterling](upgrading.md) and
  [Sterling in plain Gradle](plain-gradle.md).

The [roadmap](https://github.com/balakmran/sterling/blob/main/ROADMAP.md), [changelog](https://github.com/balakmran/sterling/blob/main/CHANGELOG.md),
[security policy](https://github.com/balakmran/sterling/blob/main/SECURITY.md) and
[contributing guide](https://github.com/balakmran/sterling/blob/main/CONTRIBUTING.md) are in the repository, and Sterling
is under the [Apache License 2.0](https://github.com/balakmran/sterling/blob/main/LICENSE).
