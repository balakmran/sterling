# Sterling

![Sterling: one code-quality gate for Java. Gradle plugin.](assets/banner.png)

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.

## Installation

<!-- x-release-please-start-version -->
```kotlin title="build.gradle.kts"
plugins {
    java
    id("dev.balakmran.sterling") version "0.9.0"
}

repositories { mavenCentral() }
```
<!-- x-release-please-end -->

Sterling never applies `java` for you, works before or after it (and stays idle
without it), and uses the same `sterling { }` block in Groovy (`id
'dev.balakmran.sterling' version '...'`).

### First run

```bash
./gradlew stlInfo    # what Sterling will check, and how strictly
./gradlew stlFmt     # format every source once
./gradlew build      # compile, test, and run the gate
```

See Sterling on a sample service in [A tour of Sterling](tour.md), add it to an
existing codebase in [Adopting Sterling](adopting.md), or replace an existing
setup in [Migrating](migrating.md). [An example Spring Boot 4
service](https://github.com/balakmran/sterling-example-spring-boot) runs the gate in CI, with a demo for each tool.

## What Sterling checks

Apply one plugin, and `./gradlew build` checks formatting, finds bugs and
possible `NullPointerException`s at compile time, scans the bytecode, and
enforces test coverage:

| Tool | What it does | Sterling task | Guide |
|---|---|---|---|
| [google-java-format](https://github.com/google/google-java-format), via [Spotless](https://github.com/diffplug/spotless) | Formats Java sources | `stlFmt`, `stlFmtCheck` | [Formatting](formatting.md) |
| [Error Prone](https://errorprone.info) | Finds common bugs at compile time | `stlLint` | [Error Prone](error-prone.md) |
| [NullAway](https://github.com/uber/NullAway), with [JSpecify](https://jspecify.dev) annotations | Finds possible `NullPointerException`s at compile time in `@NullMarked` code | `stlLint` | [NullAway](nullaway.md) |
| [SpotBugs](https://spotbugs.github.io) | Finds bug patterns in bytecode | `stlBugs` | [SpotBugs](spotbugs.md) |
| [JaCoCo](https://www.jacoco.org/jacoco/) | Measures and enforces test coverage | `stlCov` | [Coverage](coverage.md) |

They run at different points of a build, so a compile error hides what
SpotBugs and JaCoCo would find until it's fixed:

![google-java-format reads the source files and needs no compile; Error Prone and NullAway run inside javac as it compiles; SpotBugs then reads main's compiled classes, and JaCoCo records coverage while the tests run. A compile error stops the build before SpotBugs, the tests and JaCoCo.](assets/tool-order.svg)

One setting, the [**profile**](configuration.md#profile-defaults) (`LENIENT`,
`STANDARD`, or `STRICT`), decides how strict all of them are. Every tool can
also be switched off or tuned on its own.

## Why Sterling

- **One plugin instead of a hand-written `build-logic`.** Five tools, wired
  so that only one gate attaches to `check`, with no `afterEvaluate`, and
  compatible with the configuration cache.
- **Versions tested together.** Each Sterling release pins every tool and is
  tested on Gradle 9.0 and the latest, with Java 21 and 25. A tool upgrade
  that can fail your build arrives as a minor release, with a note saying so.
- **One gate for people and coding agents.** `stlFmt` fixes formatting,
  `stlCheck` answers "is this ready?" the same way locally and in CI, and
  [an agent plugin](#with-a-coding-agent) teaches agents to use them.

Spring's own `io.spring.nullability` plugin sets up Error Prone and NullAway
only. Sterling adds formatting, SpotBugs and coverage, and one profile for
all five. [Design principles](principles.md) says why it works the way it does.

> [!NOTE]
> **Status: release candidate for 1.0.** No setting, profile default, Gradle
> property, task name or JSON schema is expected to change before 1.0. A
> refreshed tool pin can still bring new findings, and the
> [changelog](https://github.com/balakmran/sterling/blob/main/CHANGELOG.md)
> says when. What comes next is in the
> [roadmap](https://github.com/balakmran/sterling/blob/main/ROADMAP.md).

## What it adds to a build

Spring PetClinic's build without the five tools, with them in a `build-logic`,
and with Sterling. The time a build takes beyond the first bar is what the tools
and their setup cost:

![Median build times of Spring PetClinic without the five tools, with the same tools set up by a build-logic convention plugin, and with Sterling in STANDARD: a fresh checkout takes 14.3 s, 24.1 s and 17.0 s, a clean build with a warm daemon 10.0 s, 13.1 s and 10.9 s, and a build after one file changed 8.7 s, 11.1 s and 9.5 s.](assets/build-time.svg)

Sterling adds less than a second to a clean `build` with a warm daemon and to a
build after a one-file change. A `build-logic` that runs the same five tools at
their default settings adds 2.4 to 3.1 seconds. On a fresh checkout without a
build cache, as on many CI runners, Sterling is 7 seconds faster than that
`build-logic`, which compiles its Kotlin first.
[Compatibility](compatibility.md#build-time) has every number, `STRICT`'s and a
tuned `build-logic`'s too, where the time goes, and how it was measured.

## Requirements

| Requirement | Details |
|---|---|
| **Java 21 or later** | Needed for both the project toolchain (Error Prone runs inside `javac`) and the Gradle daemon JVM (google-java-format runs inside it; pin with `./gradlew updateDaemonJvm --jvm-version=21` or `25`). Sterling fails fast on older JDKs; you can still ship Java 17 bytecode with `options.release = 17` |
| **Gradle 9.0 or later** | Tested on Gradle 9.0.0 and the latest stable release, with the configuration cache on (see [Compatibility](compatibility.md)) |
| **Java project** | Android projects and modules with Kotlin sources aren't supported; Sterling warns when it finds one (see [Compatibility](compatibility.md#not-supported)) |
| **`mavenCentral()`** | Downloads google-java-format, Error Prone, NullAway, JSpecify, SpotBugs and JaCoCo only for the tools that are on |

## With a coding agent

Sterling has an agent plugin for Claude Code, GitHub Copilot and Codex. Ask
your agent to "add Sterling to this project" and it adopts Sterling as
reviewable commits. It can also fix what `stlCheck` reports, [bump vulnerable
dependencies](vulnerabilities.md) as far as the gate allows, upgrade Sterling,
and write Java that passes the gate the first time. In Claude Code:

```bash
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran
```

Install it for Copilot or Codex, and see what each skill does, in
[Using Sterling with a coding agent](agents.md).

## Where next

- **[A tour of Sterling](tour.md):** one small Java service with a bug for
  each tool, what the gate reports, and an agent fixing it.
- **[Adopting Sterling](adopting.md):** add Sterling PR by PR to an existing
  codebase, multi-module builds, Spring Boot, and git hooks.
- **[Migrating to Sterling](migrating.md):** move from Spring's NullAway
  snippet or a hand-written `build-logic`.
- **[Configuring Sterling](configuration.md):** profiles (`LENIENT`,
  `STANDARD`, `STRICT`), the `sterling { }` block, and every setting.
- **[Versions and reports](tools.md):** pinned tool versions, console and
  JSON findings, and suppressing individual findings.
- **[Tasks](tasks.md):** every `stl*` task, what each one runs, and
  what `stlInfo` prints.

The reference also has [Compatibility](compatibility.md),
[Upgrading](upgrading.md), [Troubleshooting](troubleshooting.md) and
[Sterling in plain Gradle](plain-gradle.md).
