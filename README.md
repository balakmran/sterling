# Sterling

![Sterling: one code-quality gate for Java. Gradle plugin.](docs/assets/banner.png)

[![Gradle Plugin Portal](https://img.shields.io/gradle-plugin-portal/v/dev.balakmran.sterling)](https://plugins.gradle.org/plugin/dev.balakmran.sterling)
[![CI](https://github.com/balakmran/sterling/actions/workflows/ci.yml/badge.svg?event=pull_request)](https://github.com/balakmran/sterling/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/balakmran/sterling/badge)](https://scorecard.dev/viewer/?uri=github.com/balakmran/sterling)

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.

**Verify the Java your coding agent writes, with one plugin line.** Sterling
replaces your hand-written `build-logic` with a single gate for formatting, null
checks, bug detection, and test coverage. Agents, developers, and CI all run the
same `stlCheck`.

Documentation: <https://balakmran.github.io/sterling/>

<!-- x-release-please-start-version -->
```kotlin
plugins {
    java
    id("dev.balakmran.sterling") version "0.13.0"
}

repositories { mavenCentral() }
```
<!-- x-release-please-end -->

With the plugin applied, `./gradlew build` checks formatting, catches common
bugs and possible `NullPointerException`s at compile time, scans the bytecode,
and enforces test coverage:

| Tool | What it does | Sterling task |
|---|---|---|
| [google-java-format](https://github.com/google/google-java-format), via [Spotless](https://github.com/diffplug/spotless) | Formats Java sources | `stlFmt`, `stlFmtCheck` |
| [Error Prone](https://errorprone.info) | Finds common bugs at compile time | `stlLint` |
| [NullAway](https://github.com/uber/NullAway), with [JSpecify](https://jspecify.dev) annotations | Finds possible `NullPointerException`s at compile time, in code marked `@NullMarked` | `stlLint` |
| [SpotBugs](https://spotbugs.github.io) | Finds bug patterns in bytecode | `stlBugs` |
| [JaCoCo](https://www.jacoco.org/jacoco/) | Measures and enforces test coverage | `stlCov` |

A single setting, the
[**profile**](https://balakmran.github.io/sterling/configuration/#profile-defaults),
controls how strict they all are. You can also tune each tool or turn it off.

## Fast by default

Sterling adds 0.9 seconds to a clean build of Spring PetClinic. The same tools,
set up by a `build-logic` convention plugin at their defaults, add 3.1 seconds:

![Median build times of Spring PetClinic without the five tools, with the same tools set up by a build-logic convention plugin, and with Sterling in STANDARD. A fresh checkout takes 14.3 s, 24.1 s, and 17.0 s. A clean build with a warm daemon takes 10.0 s, 13.1 s, and 10.9 s. A build after one file changed takes 8.7 s, 11.1 s, and 9.5 s.](docs/assets/build-time.svg)

[Performance](https://balakmran.github.io/sterling/performance/) has every
result, multi-module builds, and how they were measured.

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
CI.

Spring's `io.spring.nullability` plugin only sets up NullAway, running inside
Error Prone with its other checks off. Sterling also runs those checks, covers
formatting, SpotBugs, and coverage, and configures all five tools through one
profile. [The two
compared](https://balakmran.github.io/sterling/migrating/#from-springs-nullaway-snippet)
says when Spring's is enough.

> **Status: 0.x, shaped by the teams that adopt it.** A setting, task name,
> Gradle property, or JSON schema field is renamed or removed only after it has
> printed a deprecation warning for at least one minor release, and the
> [upgrade notes](https://balakmran.github.io/sterling/upgrading/) say what to
> change. A minor release can also change a profile default or report new
> findings from updated tools, and the [changelog](CHANGELOG.md) tells you when
> it does. Using Sterling?
> [Open an issue](https://github.com/balakmran/sterling/issues/new/choose)
> with what got in your way. The [roadmap](ROADMAP.md) says how 1.0 will be decided.

## Requirements

- **Java 21 or later**, both for the project's toolchain (Error Prone runs
  inside javac) and for the JDK that runs the Gradle daemon (google-java-format
  runs inside it). You can pin the daemon's JDK with
  `./gradlew updateDaemonJvm --jvm-version=21` (or 25).

  Sterling fails fast with a clear message if either one is older. Java 17 isn't
  supported, but you can still ship Java 17 bytecode by compiling with a newer
  JDK and `options.release = 17`.
- **Gradle 9.0 or later.** Sterling is a Gradle plugin, and there's no Maven
  version.
- **A Java project.** Android projects and modules with Kotlin sources aren't
  supported, and Sterling warns when it finds one (see
  [Compatibility](https://balakmran.github.io/sterling/compatibility/#not-supported)).
- **`mavenCentral()`** in the project's repositories. Sterling downloads
  google-java-format, Error Prone, NullAway, JSpecify, SpotBugs, and the JaCoCo
  agent from there, and skips the ones you've turned off.

## Installation

Most projects only need the plugin block at the top of this page. With the
default `STANDARD` profile, `./gradlew build` runs the whole gate.

Sterling doesn't apply the `java` plugin for you, and it doesn't matter which of
the two you apply first. In a project without `java`, the tools stay off and the
`stl*` tasks have nothing to run. In a Groovy build script, use
`id 'dev.balakmran.sterling' version '...'`; the `sterling { }` block is the
same.

### First run

```bash
./gradlew stlInfo    # what Sterling will check, and how strictly
./gradlew stlFmt     # format every source once
./gradlew build      # compile, test, and run the gate
```

To see what Sterling finds in your code before you add it, [run the
trial](https://balakmran.github.io/sterling/trial/). It doesn't change your build.

If your project already has a lot of code, start with
[Adopting Sterling](https://balakmran.github.io/sterling/adopting/). If it
already configures Spotless, SpotBugs, or NullAway, see
[Migrating](https://balakmran.github.io/sterling/migrating/).

Some common setups:

- With Spring Boot, apply Sterling next to the Spring Boot plugin. See [Spring
  Boot](https://balakmran.github.io/sterling/adopting/#spring-boot) and [an
  example service](https://github.com/balakmran/sterling-example-spring-boot).
- If existing code has too many findings or too few tests, set
  `sterling.newCodeFrom` to [gate only new
  code](https://balakmran.github.io/sterling/adopting/#gate-only-new-code).
- In a multi-module build, apply Sterling from a [convention
  plugin](https://balakmran.github.io/sterling/adopting/#multi-module-builds).
- If you use a coding agent, the
  [agent plugin](https://balakmran.github.io/sterling/agents/) can add Sterling,
  fix its findings, bump vulnerable dependencies, and upgrade Sterling later.

## Documentation

Get started:

- [A tour of Sterling](https://balakmran.github.io/sterling/tour/): the gate on
  a small Java service, one tool at a time
- [Trying Sterling](https://balakmran.github.io/sterling/trial/): see what it
  finds in your code without changing the build
- [Installation](https://balakmran.github.io/sterling/installation/):
  requirements, the plugin block, and the first run
- [Performance](https://balakmran.github.io/sterling/performance/): what Sterling
  adds to a build, and how it was measured
- [Design principles](https://balakmran.github.io/sterling/principles/): why
  Sterling works the way it does

Guides:

- [Adopting Sterling](https://balakmran.github.io/sterling/adopting/): the first
  reformat, multi-module builds, Spring Boot, git hooks, and unreleased builds
- [Migrating to Sterling](https://balakmran.github.io/sterling/migrating/):
  moving from Spring's NullAway snippet or a hand-written `build-logic`
  convention plugin
- [Continuous integration](https://balakmran.github.io/sterling/ci/): a GitHub
  Actions workflow to copy, and checking only new code
- [Sterling for platform
  teams](https://balakmran.github.io/sterling/platform-teams/): one company
  plugin for many services, with shared settings and upgrades
- [Upgrading Sterling](https://balakmran.github.io/sterling/upgrading/): what
  changes in each release
- [Troubleshooting](https://balakmran.github.io/sterling/troubleshooting/):
  Sterling's error messages and how to fix them

Tools:

- [Formatting](https://balakmran.github.io/sterling/formatting/), [Error
  Prone](https://balakmran.github.io/sterling/error-prone/),
  [NullAway](https://balakmran.github.io/sterling/nullaway/),
  [SpotBugs](https://balakmran.github.io/sterling/spotbugs/), and
  [Coverage](https://balakmran.github.io/sterling/coverage/): a page for each
  tool
- [Versions and reports](https://balakmran.github.io/sterling/tools/): pinned
  versions, upgrades, console output, and suppressing a finding

Coding agents:

- [Using Sterling with a coding
  agent](https://balakmran.github.io/sterling/agents/): the agent plugin for
  Claude Code, GitHub Copilot, and Codex
- [Fixing vulnerable
  dependencies](https://balakmran.github.io/sterling/vulnerabilities/): how an
  agent bumps dependencies with known CVEs, and what a passing gate proves

Reference:

- [Configuration](https://balakmran.github.io/sterling/configuration/):
  profiles, the `sterling { }` block, every setting, and each tool's DSL
- [Tasks](https://balakmran.github.io/sterling/tasks/): what each `stl*` task
  does, and what `stlInfo` prints
- [Compatibility](https://balakmran.github.io/sterling/compatibility/): the
  Gradle, Java, and tool versions each release was tested with
- [Sterling in plain
  Gradle](https://balakmran.github.io/sterling/plain-gradle/): the same setup as
  build scripts you can copy

The repository also has a [security policy](SECURITY.md), a
[roadmap](ROADMAP.md), a [changelog](CHANGELOG.md), and a
[contributing guide](CONTRIBUTING.md) for building and testing Sterling.

## License

[Apache License 2.0](LICENSE)
