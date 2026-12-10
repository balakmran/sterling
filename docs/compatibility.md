# Compatibility

What each Sterling release was tested with, newest first. The tool versions are
the ones Sterling pins (see [the tools](tools.md#pinned-tool-versions)), and
[Upgrading Sterling](upgrading.md) says what changed between releases.

| Sterling | Error Prone | NullAway | JSpecify | SpotBugs | JaCoCo | google-java-format | Spotless |
|---|---|---|---|---|---|---|---|
| 0.8.0 | 2.53.0 | 0.14.4 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.12.0 |
| 0.7.0 | 2.53.0 | 0.14.4 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.12.0 |
| 0.6.0 | 2.53.0 | 0.14.4 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.12.0 |
| 0.5.0 | 2.53.0 | 0.14.4 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.12.0 |
| 0.4.0 | 2.53.0 | 0.14.4 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.12.0 |
| 0.3.0 | 2.53.0 | 0.14.4 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.12.0 |
| 0.2.0 | 2.52.0 | 0.14.3 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.11.0 |
| 0.1.0 | 2.52.0 | 0.14.3 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.11.0 |

## Gradle and Java

Every release since 0.1.0:

| | Supported | Tested |
|---|---|---|
| Gradle | 9.0 or later | 9.0.0 and the latest stable at release time |
| Project toolchain | Java 21 or later | 21 and 25 |
| Gradle daemon JVM | Java 21 or later | 21 |

- **CI matrix:** the Linux build runs one cell of this matrix on every pull
  request that changes the plugin. The Windows build runs some of its
  functional tests on those pull requests, and the full build and cell on
  `main` and release pull requests. The other three cells run locally before
  each release.
- **Isolated Projects:** from 0.4.0, Sterling is tested in a multi-module build
  with `org.gradle.isolated-projects=true` on Gradle 9.7 and later, on every
  pull request that changes the plugin, and declares it on the Plugin Portal.
  Gradle calls the feature incubating, so a release of Spotless, SpotBugs,
  Error Prone or a plugin of yours can still report a violation that Sterling
  can't fix.
- **Pre-release checks:** before each release the next Gradle (a release
  candidate or nightly) and the latest JDK are tried once. A problem found there
  is reported, not a promise: the matrix above is what a release is held to.

> [!NOTE]
> Java 17 isn't supported: Error Prone runs inside javac, and
> google-java-format runs inside the Gradle daemon. A project can still ship
> older bytecode with `options.release`. Sterling's own bytecode targets
> Java 17, so on a daemon older than 21 it can say so rather than fail to load.

## Build time

What Sterling adds to a build, and what the same five tools cost when a
`build-logic` convention plugin sets them up instead, measured on [Spring
PetClinic](https://github.com/spring-projects/spring-petclinic) at commit
`1a87d29`: 30 main classes, about 1,900 lines, and 20 test classes. Each time
is the median of five runs after one warm-up, or of three for a new daemon or
a fresh checkout:

![Median build times of Spring PetClinic with Gradle alone, with the same five tools set up by a build-logic convention plugin, and with Sterling in STANDARD: a fresh checkout takes 14.4 s, 24.1 s and 19.0 s, a clean build with a warm daemon 11.0 s, 13.8 s and 13.7 s, and a build after one file changed 9.0 s, 11.4 s and 11.5 s.](assets/build-time.svg)

| Build | Gradle alone | `build-logic` | Sterling `STANDARD` | Sterling `STRICT` |
|---|---|---|---|---|
| Fresh checkout | 14.4 s | 24.1 s | 19.0 s | not measured |
| Clean build, new daemon | 13.1 s | 17.6 s | 17.2 s | 17.9 s |
| Clean build, warm daemon | 11.0 s | 13.8 s | 13.7 s | 13.6 s |
| One file changed | 9.0 s | 11.4 s | 11.5 s | 11.3 s |
| Nothing changed | 0.37 s | 0.48 s | 0.45 s | 0.38 s |

- **Sterling adds about 3 seconds** to a clean build with a warm daemon and to
  a build after a one-file change, about 25% to 30% of PetClinic's build. Its
  share of another build depends on how long that build already takes.
- **The tools cost the same either way.** Once the daemon is warm, a
  `build-logic` that runs the same tools, set up as [Sterling in plain
  Gradle](plain-gradle.md) shows, takes as long as Sterling. A `build-logic`
  that does more, such as analysing test classes with SpotBugs or running
  without the configuration cache, takes longer; that wasn't measured here.
- **A fresh checkout is where `build-logic` costs more:** 5 seconds here, to
  compile its Kotlin convention plugin before anything else runs. That's every
  CI build whose runner keeps no Gradle build cache between runs. Sterling is a
  published plugin, so there's nothing to compile.
- **`STRICT` costs no more** than `STANDARD` on PetClinic.

In one profiled clean build, SpotBugs took 1.7 s, the tests 1.3 s longer with
JaCoCo's agent, the two compiles 1.2 s longer with Error Prone and NullAway,
and the formatting check 0.3 s. SpotBugs runs while the tests do, so the build
takes about 3 s longer rather than their sum.

How it was measured:

- **Gradle alone:** PetClinic's own `build.gradle` with its Checkstyle,
  Spring Java Format, nohttp and JaCoCo setup removed, a Java 25 toolchain,
  and the configuration cache on.
- **`build-logic`:** the same build applying a precompiled Kotlin convention
  plugin from an included `build-logic`, which holds the scripts in [Sterling
  in plain Gradle](plain-gradle.md) with `STANDARD`'s settings and a
  `stlCheck` task wired to `check`. It also turns off SpotBugs on Spring Boot's
  AOT source sets, as Sterling does.
- **Sterling:** the same build with the Sterling plugin applied, and one
  `gradle.properties` per profile.
- **In every copy with the tools,** every main package is `@NullMarked`, so
  NullAway checks all of it, and findings are made non-failing so every tool
  runs to the end: Error Prone's errors are warnings, its warnings aren't
  errors, `STRICT` included, and coverage thresholds are 0.
  Every copy has the sources `stlFmt` formatted.
- **The builds:** `./gradlew build --no-build-cache`. A clean build runs
  `clean` first, untimed; a new daemon is `--no-daemon`. A fresh checkout also
  deletes the project's `.gradle` and `build` directories, `build-logic`'s
  included, but keeps the downloaded dependencies and plugins in
  `~/.gradle`. "One file changed" edits a private constant in `Owner.java`, so
  compilation, the tests and every check run again. Docker was off, so the two
  Testcontainers tests were skipped.
- **The machine:** Apple M5 Pro (18 cores), macOS 27.2.1, JDK 25.0.5 and
  Gradle 9.9.3, on 2026-12-10.

## Not supported

- **Android.** Sterling configures the `java` plugin's source sets, which an
  Android project doesn't have, so it does nothing there.
- **Kotlin sources.** A module with Kotlin sources isn't analysed as Kotlin:
  google-java-format, Error Prone and NullAway see only the Java sources.
- **Maven.** Sterling is a Gradle plugin.

Sterling warns when it finds the Kotlin JVM plugin or an Android plugin in a
project, and `stlInfo` lists the plugin under `Not supported` (`unsupportedPlugins`
in the JSON). The warning appears when the project is configured, so a
configuration cache hit doesn't repeat it. It never fails the build.
