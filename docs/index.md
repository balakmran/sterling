# Sterling

![Sterling: one code-quality gate for Java. Gradle plugin.](assets/banner.png)

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.

**Verify the Java your coding agent writes, with one plugin line.** Sterling
replaces your hand-written `build-logic` with a single gate for formatting, null
checks, bug detection, and test coverage. Agents, developers, and CI all run the
same `stlCheck`.

To add it to a project, see [Installation](installation.md). It needs Java 21 and
Gradle 9.0, or later versions, and there's no Maven version. To see what it finds
in your code first, [run the trial](trial.md), which doesn't change your build.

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

## Fast by default

Sterling adds 0.9 seconds to a clean build of Spring PetClinic. The same tools,
set up by a `build-logic` convention plugin at their defaults, add 3.1 seconds:

![Median build times of Spring PetClinic without the five tools, with the same tools set up by a build-logic convention plugin, and with Sterling in STANDARD. A fresh checkout takes 14.3 s, 24.1 s, and 17.0 s. A clean build with a warm daemon takes 10.0 s, 13.1 s, and 10.9 s. A build after one file changed takes 8.7 s, 11.1 s, and 9.5 s.](assets/build-time.svg)

[Performance](performance.md) has every result, multi-module builds, and how
they were measured.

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
> [Open an issue](https://github.com/balakmran/sterling/issues/new/choose)
> with what got in your way. The
> [roadmap](https://github.com/balakmran/sterling/blob/main/ROADMAP.md) says how
> 1.0 will be decided.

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

- **[Tour](tour.md):** see the gate find a bug with each tool in a small Java
  service, then watch an agent fix them.
- **[Trial](trial.md):** see what Sterling finds in your code without changing
  your build.
- **[Adopting](adopting.md):** add Sterling to an existing codebase one PR at a
  time, or set it up for multi-module builds, Spring Boot, and git hooks.
- **[Migrating](migrating.md):** replace Spring's NullAway snippet or a
  hand-written `build-logic` convention plugin.
- **[Continuous integration](ci.md):** copy a GitHub Actions workflow, and check
  only what a pull request changes.
- **[Configuration](configuration.md):** choose a profile and look up any
  setting in the `sterling { }` block.
- **[Versions and reports](tools.md):** read the console and JSON findings,
  suppress a finding, and check the pinned tool versions.
- **[Troubleshooting](troubleshooting.md):** look up an error message and its
  fix.

There are also pages on [Sterling for platform teams](platform-teams.md),
[upgrading](upgrading.md), [every `stl*` task](tasks.md),
[compatibility](compatibility.md), and [Sterling in plain
Gradle](plain-gradle.md). To see the gate on a real service,
look at [the example Spring Boot 4
service](https://github.com/balakmran/sterling-example-spring-boot).
