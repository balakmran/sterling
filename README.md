# Sterling

![Sterling: one code-quality gate for Java. Gradle plugin.](docs/assets/banner.png)

[![Gradle Plugin Portal](https://img.shields.io/gradle-plugin-portal/v/dev.balakmran.sterling)](https://plugins.gradle.org/plugin/dev.balakmran.sterling)
[![CI](https://github.com/balakmran/sterling/actions/workflows/ci.yml/badge.svg?event=pull_request)](https://github.com/balakmran/sterling/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/balakmran/sterling/badge)](https://scorecard.dev/viewer/?uri=github.com/balakmran/sterling)

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.

Documentation: <https://balakmran.github.io/sterling/>

<!-- x-release-please-start-version -->
```kotlin
plugins {
    java
    id("dev.balakmran.sterling") version "0.9.0"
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
| [SpotBugs](https://spotbugs.github.io) | Finds bug patterns in bytecode | `stlBugs` |
| [JaCoCo](https://www.jacoco.org/jacoco/) | Measures and enforces test coverage | `stlCov` |

One setting, the [**profile**](https://balakmran.github.io/sterling/configuration/#profile-defaults), decides how strict all of them are. Every tool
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

> **Status: release candidate for 1.0.** No setting, profile default, Gradle
> property, task name or JSON schema is expected to change before 1.0. A
> refreshed tool pin can still bring new findings, and the
> [changelog](CHANGELOG.md) says when. What comes next is in the
> [roadmap](ROADMAP.md).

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
  [Compatibility](https://balakmran.github.io/sterling/compatibility/#not-supported)).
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
[Adopting Sterling](https://balakmran.github.io/sterling/adopting/). One that sets up Spotless, SpotBugs or
NullAway itself? See [Migrating](https://balakmran.github.io/sterling/migrating/).

More in the guide:

- **Spring Boot:** apply Sterling next to the Spring Boot plugin; see
  [Spring Boot](https://balakmran.github.io/sterling/adopting/#spring-boot), and
  [an example service](https://github.com/balakmran/sterling-example-spring-boot).
- **Brownfield coverage:** hold new code to the threshold with
  `coverage.newCodeFrom`; see [New-code coverage](https://balakmran.github.io/sterling/coverage/#new-code-coverage).
- **Multi-module builds:** apply Sterling from a convention plugin; see
  [the recipe](https://balakmran.github.io/sterling/adopting/#multi-module-builds).
- **Coding agents:** an agent plugin adds Sterling, fixes what the gate finds
  and vulnerable dependencies, and upgrades it; see [Using Sterling with a coding agent](https://balakmran.github.io/sterling/agents/).

## Documentation

- [A tour of Sterling](https://balakmran.github.io/sterling/tour/): the gate on a small Java service, tool by tool.
- [Design principles](https://balakmran.github.io/sterling/principles/): why Sterling works the way
  it does.
- [Adopting Sterling](https://balakmran.github.io/sterling/adopting/): a first reformat, multi-module
  builds, Spring Boot, git hooks, unreleased builds.
- [Migrating to Sterling](https://balakmran.github.io/sterling/migrating/): from Spring's NullAway
  snippet or a hand-written `build-logic`.
- [Using Sterling with a coding agent](https://balakmran.github.io/sterling/agents/): the agent plugin for
  Claude Code, GitHub Copilot and Codex.
- [Fixing vulnerable dependencies](https://balakmran.github.io/sterling/vulnerabilities/): how an
  agent bumps dependencies with known CVEs, and what a passing gate proves.
- [Versions and reports](https://balakmran.github.io/sterling/tools/): pinned versions, what an upgrade
  can change, console output and suppressing a finding. Each tool has its own page:
  [Formatting](https://balakmran.github.io/sterling/formatting/),
  [Error Prone](https://balakmran.github.io/sterling/error-prone/),
  [NullAway](https://balakmran.github.io/sterling/nullaway/),
  [SpotBugs](https://balakmran.github.io/sterling/spotbugs/) and
  [Coverage](https://balakmran.github.io/sterling/coverage/).
- [Configuring Sterling](https://balakmran.github.io/sterling/configuration/): profiles, the
  `sterling { }` block, every setting, and the tools' own DSLs.
- [Tasks](https://balakmran.github.io/sterling/tasks/): what each `stl*` task does, and what `stlInfo`
  prints.
- [Compatibility](https://balakmran.github.io/sterling/compatibility/): the Gradle, Java and tool
  versions each release was tested with.
- [Upgrading Sterling](https://balakmran.github.io/sterling/upgrading/): what each release changes.
- [Troubleshooting](https://balakmran.github.io/sterling/troubleshooting/): each error Sterling prints, by
  its exact text, and the fix.
- [Sterling in plain Gradle](https://balakmran.github.io/sterling/plain-gradle/): what Sterling
  configures, as build scripts you can copy.
- [Security policy](SECURITY.md).
- [Roadmap](ROADMAP.md) and [changelog](CHANGELOG.md).
- [Contributing](CONTRIBUTING.md): building and testing Sterling.

## License

[Apache License 2.0](LICENSE)
