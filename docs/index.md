# Sterling

![Sterling: one code-quality gate for Java. Gradle plugin.](assets/banner.png)

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.

**Verify the Java your coding agent writes, with one plugin line.** Sterling
replaces your hand-written `build-logic` with a single gate for formatting, null
checks, bug detection, and test coverage. Agents, developers, and CI all run the
same `stlCheck`.

## Installation

<!-- x-release-please-start-version -->
```kotlin title="build.gradle.kts"
plugins {
    java
    id("dev.balakmran.sterling") version "0.12.0"
}

repositories { mavenCentral() }
```
<!-- x-release-please-end -->

Sterling doesn't apply the `java` plugin for you. You can apply the two in
either order, and Sterling does nothing in a project without `java`. In a Groovy
build script, use `id 'dev.balakmran.sterling' version '...'`; the
`sterling { }` block is the same.

### First run

```bash
./gradlew stlInfo    # what Sterling will check, and how strictly
./gradlew stlFmt     # format every source once
./gradlew build      # compile, test, and run the gate
```

[A tour of Sterling](tour.md) shows the gate running on a sample service. If you
have an existing codebase, start with [Adopting Sterling](adopting.md), or with
[Migrating](migrating.md) if it already uses some of these tools. There's also
[an example Spring Boot 4
service](https://github.com/balakmran/sterling-example-spring-boot) that runs
the gate in CI and has a demo for each tool.

## What Sterling checks

With the plugin applied, `./gradlew build` checks formatting, catches common
bugs and possible `NullPointerException`s at compile time, scans the bytecode,
and enforces test coverage:

| Tool | What it does | Sterling task | Guide |
|---|---|---|---|
| [google-java-format](https://github.com/google/google-java-format), via [Spotless](https://github.com/diffplug/spotless) | Formats Java sources | `stlFmt`, `stlFmtCheck` | [Formatting](formatting.md) |
| [Error Prone](https://errorprone.info) | Finds common bugs at compile time | `stlLint` | [Error Prone](error-prone.md) |
| [NullAway](https://github.com/uber/NullAway), with [JSpecify](https://jspecify.dev) annotations | Finds possible `NullPointerException`s at compile time in `@NullMarked` code | `stlLint` | [NullAway](nullaway.md) |
| [SpotBugs](https://spotbugs.github.io) | Finds bug patterns in bytecode | `stlBugs` | [SpotBugs](spotbugs.md) |
| [JaCoCo](https://www.jacoco.org/jacoco/) | Measures and enforces test coverage | `stlCov` | [Coverage](coverage.md) |

The tools run at different points in the build. A compile error stops it before
SpotBugs and JaCoCo run, so you won't see their findings until you fix it:

![google-java-format reads only the source files, so it doesn't wait for the compile. Error Prone and NullAway run inside javac as it compiles. SpotBugs then reads main's compiled classes, and JaCoCo records coverage while the tests run. A compile error stops the build before SpotBugs, the tests, and JaCoCo.](assets/tool-order.svg)

A single setting, the [**profile**](configuration.md#profile-defaults)
(`LENIENT`, `STANDARD`, or `STRICT`), controls how strict they all are. You can
also tune each tool or turn it off.

## Why Sterling

Sterling replaces the `build-logic` convention plugin you would otherwise write
to wire these five tools together. Only one task, `stlCheck`, is attached to
`check`. The plugin doesn't use `afterEvaluate`, and it works with the
configuration cache.

Each release pins every tool version and is tested on Gradle 9.0 and the latest
release, with Java 21 and 25. If a tool upgrade can fail your build, it ships in
a minor release with a note that says so.

Developers, coding agents, and CI all use the same gate. `stlFmt` fixes
formatting, and `stlCheck` tells you whether a change is ready, locally or in
CI. [An agent plugin](#with-a-coding-agent) teaches agents to use both.

Spring's `io.spring.nullability` plugin only sets up NullAway, running inside
Error Prone with its other checks off. Sterling also runs those checks, covers
formatting, SpotBugs, and coverage, and configures all five tools through one
profile. [The two compared](migrating.md#from-springs-nullaway-snippet) says
when Spring's is enough, and [Design principles](principles.md) explains why
Sterling works the way it does.

> [!NOTE]
> **Status: 0.x, shaped by the teams that adopt it.** A setting, task name,
> Gradle property, or JSON schema field is renamed or removed only after it has
> printed a deprecation warning for at least one minor release, and the
> [upgrade notes](upgrading.md) say what to change. A minor release can also
> change a profile default or report new findings from updated tools, and the
> [changelog](https://github.com/balakmran/sterling/blob/main/CHANGELOG.md)
> tells you when it does. Using Sterling?
> [Open an issue](https://github.com/balakmran/sterling/issues) with what got in
> your way. The
> [roadmap](https://github.com/balakmran/sterling/blob/main/ROADMAP.md) says how
> 1.0 will be decided.

## Effect on build time

This chart compares Spring PetClinic's build without the five tools, with the
tools set up in a `build-logic` convention plugin, and with Sterling. Anything
beyond the first bar is the cost of the tools and their setup:

![Median build times of Spring PetClinic without the five tools, with the same tools set up by a build-logic convention plugin, and with Sterling in STANDARD. A fresh checkout takes 14.3 s, 24.1 s, and 17.0 s. A clean build with a warm daemon takes 10.0 s, 13.1 s, and 10.9 s. A build after one file changed takes 8.7 s, 11.1 s, and 9.5 s.](assets/build-time.svg)

With a warm daemon, Sterling adds less than a second to a clean `build` or to a
build after a one-file change. A `build-logic` convention plugin that runs the
same five tools at their default settings adds 2.4 to 3.1 seconds.

On a fresh checkout without a build cache, which is how many CI runners work,
Sterling is 7 seconds faster, because `build-logic` has to compile its Kotlin
first. [Compatibility](compatibility.md#build-time) has the full results,
including `STRICT` and a tuned convention plugin, and how they were measured.

## Requirements

| Requirement | Details |
|---|---|
| **Java 21 or later** | Needed for both the project toolchain (Error Prone runs inside `javac`) and the Gradle daemon JVM (google-java-format runs inside it). You can pin the daemon JVM with `./gradlew updateDaemonJvm --jvm-version=21` or `25`. Sterling fails fast on older JDKs, but you can still ship Java 17 bytecode with `options.release = 17` |
| **Gradle 9.0 or later** | Sterling is a Gradle plugin, and there's no Maven version. Tested on Gradle 9.0.0 and the latest stable release with the configuration cache on (see [Compatibility](compatibility.md)) |
| **Java project** | Android projects and modules with Kotlin sources aren't supported, and Sterling warns when it finds one (see [Compatibility](compatibility.md#not-supported)) |
| **`mavenCentral()`** | Sterling downloads google-java-format, Error Prone, NullAway, JSpecify, SpotBugs, and JaCoCo from there, and skips the ones you've turned off |

## With a coding agent

Sterling has an agent plugin for Claude Code, GitHub Copilot, and Codex. Ask
your agent to "add Sterling to this project" and it sets Sterling up in a series
of reviewable commits. It can also fix what `stlCheck` reports, [bump vulnerable
dependencies](vulnerabilities.md) as far as the gate allows, upgrade Sterling,
and write Java that passes the gate the first time.

To install it in Claude Code:

```bash
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran
```

[Using Sterling with a coding agent](agents.md) has the steps for Copilot and
Codex, and describes each skill.

## Where next

- **[A tour of Sterling](tour.md):** run the gate on a small Java service with a
  bug for each tool, then watch an agent fix it.
- **[Adopting Sterling](adopting.md):** add Sterling to an existing codebase one
  PR at a time, or set it up for multi-module builds, Spring Boot, and git
  hooks.
- **[Migrating to Sterling](migrating.md):** move from Spring's NullAway snippet
  or a hand-written `build-logic` convention plugin.
- **[Configuration](configuration.md):** choose a profile and look up any
  setting in the `sterling { }` block.
- **[Versions and reports](tools.md):** check the pinned tool versions, read the
  console and JSON findings, and suppress a finding.
- **[Tasks](tasks.md):** see what each `stl*` task runs and what `stlInfo`
  prints.

The reference section also has [Compatibility](compatibility.md),
[Upgrading](upgrading.md), [Troubleshooting](troubleshooting.md), and
[Sterling in plain Gradle](plain-gradle.md).
