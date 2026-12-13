# Compatibility

What each Sterling release was tested with: the tools it pins, Gradle and
Java, and what it adds to a build's time.

## Tool versions

| Sterling | Error Prone | NullAway | JSpecify | SpotBugs | JaCoCo | google-java-format | Spotless |
|---|---|---|---|---|---|---|---|
| [0.3.0](upgrading.md#020-to-030) to 0.9.0 | **2.53.0** | **0.14.4** | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | **8.12.0** |
| 0.1.0 to 0.2.0 | 2.52.0 | 0.14.3 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.11.0 |

Newest first. A row covers every release that pinned the same versions,
patch releases included. **Bold** marks a version that changed from the row
below, and the row's first release links to the [upgrade notes](upgrading.md)
that say what the change did. These are the versions Sterling pins (see
[the tools](tools.md#pinned-tool-versions)).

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
- **GraalVM native images:** Sterling works beside GraalVM's plugin,
  `org.graalvm.buildtools.native`. The gate, `nativeCompile`, `nativeTest` and
  the tracing agent (`-Pagent`) all passed on Spring PetClinic with Oracle
  GraalVM 25 on 2026-12-12; no release repeats that run. Sterling adds nothing to
  the image. Coverage comes from the tests that run on the JVM, not from
  `nativeTest`.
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
is the median of five runs with a warm daemon, or of three for a new daemon or
a fresh checkout. "Without the tools" is PetClinic with none of the five, so the
time a build takes beyond it is what the tools and their setup cost:

![Median build times of Spring PetClinic without the five tools, with the same tools set up by a build-logic convention plugin, and with Sterling in STANDARD: a fresh checkout takes 14.3 s, 24.1 s and 17.0 s, a clean build with a warm daemon 10.0 s, 13.1 s and 10.9 s, and a build after one file changed 8.7 s, 11.1 s and 9.5 s.](assets/build-time.svg)

| Build | Without the tools | `build-logic` | `build-logic`, tuned | Sterling `STANDARD` | Sterling `STRICT` |
|---|---|---|---|---|---|
| Fresh checkout | 14.3 s | 24.1 s | 22.7 s | 17.0 s | 17.1 s |
| Clean build, new daemon | 12.6 s | 16.7 s | 15.2 s | 15.2 s | 15.2 s |
| Clean build, warm daemon | 10.0 s | 13.1 s | 11.5 s | 10.9 s | 10.9 s |
| One file changed | 8.7 s | 11.1 s | 9.6 s | 9.5 s | 9.5 s |
| Nothing changed | 0.31 s | 0.38 s | 0.38 s | 0.37 s | 0.37 s |

- **Sterling adds 0.8 to 0.9 seconds** to a build with a warm daemon, clean or
  after a one-file change, about 9% of PetClinic's build. A `build-logic` that
  runs the same tools at their defaults adds 2.4 to 3.1 seconds, as Sterling
  did up to 0.9.0. Sterling's share of another build depends on how long that
  build already takes.
- **Without a running daemon it adds 2.5 to 2.7 seconds,** since the tools start
  cold too.
- **Three things make the difference.** JaCoCo instruments only your own
  classes ([Coverage](coverage.md#what-the-agent-instruments)), SpotBugs' Java
  process doesn't take every CPU from the tests beside it
  ([SpotBugs](spotbugs.md)), and Error Prone stays loaded between compiles
  ([Error Prone](error-prone.md)).
- **You can copy the first two.** The tuned `build-logic` sets them as [Sterling
  in plain Gradle](plain-gradle.md) shows, and gets most of the gain. The third
  is Sterling's own: its clean build is 0.6 seconds faster than the tuned one
  here. It saves more in a build with several modules, since each one compiles
  with Error Prone.
- **A fresh checkout is where `build-logic` costs more:** 6 to 7 seconds here,
  mostly to compile its Kotlin convention plugin before anything else runs.
  That's every CI build whose runner keeps no Gradle build cache between runs.
  Sterling is a published plugin, so there's nothing to compile.
- **`STRICT` costs no more** than `STANDARD` on PetClinic.

In profiled clean builds with a warm daemon, SpotBugs took 1.6 s, the tests
0.4 s longer with JaCoCo's agent, the two compiles 0.3 s longer with Error Prone
and NullAway, JaCoCo's report and verification 0.3 s, and the formatting check
0.1 s. SpotBugs runs while the tests do, so the build takes 0.9 s longer rather
than their sum.

How it was measured:

- **Without the tools:** PetClinic's own `build.gradle` with its Checkstyle,
  Spring Java Format, nohttp and JaCoCo setup removed, a Java 25 toolchain,
  and the configuration cache on.
- **`build-logic`:** the same build applying a precompiled Kotlin convention
  plugin from an included `build-logic`, which holds the scripts in [Sterling
  in plain Gradle](plain-gradle.md) with `STANDARD`'s settings and a
  `stlCheck` task wired to `check`. It also turns off SpotBugs on Spring Boot's
  AOT source sets, as Sterling does. The tuned copy has that page's JaCoCo
  `includes` and SpotBugs `jvmArgs`; the other leaves both at their defaults.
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
  `~/.gradle`. Each copy has a Gradle daemon of its own, warmed up by three
  clean builds, so no copy gains from another's. "One file changed" edits a
  private constant in `Owner.java`, so compilation, the tests and every check
  run again. Docker was off, so the two Testcontainers tests were skipped.
- **The machine:** Apple M5 Pro (18 cores), macOS 27.2.1, JDK 25.0.5 and
  Gradle 9.9.3, on 2026-12-12.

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
