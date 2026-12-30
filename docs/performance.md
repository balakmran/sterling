# Performance

Sterling adds 0.9 seconds to a clean build of Spring PetClinic with a warm
daemon. The same five tools, set up by a `build-logic` convention plugin at
their defaults, add 3.1 seconds. In a build with many modules, Sterling also
reuses SpotBugs' processes from one module to the next.

## Build time

The builds below compare what Sterling adds to a build with what the same five
tools cost when a `build-logic` convention plugin sets them up. They were
measured on [Spring
PetClinic](https://github.com/spring-projects/spring-petclinic) at commit
`1a87d29`, which has 30 main classes, about 1,900 lines, and 20 test classes.
Each time is the median of five runs with a warm daemon, or of three for a new
daemon or a fresh checkout. "Without the tools" is PetClinic with none of the
five, so anything beyond that is the cost of the tools and their setup:

![Median build times of Spring PetClinic without the five tools, with the same tools set up by a build-logic convention plugin, and with Sterling in STANDARD. A fresh checkout takes 14.3 s, 24.1 s, and 17.0 s. A clean build with a warm daemon takes 10.0 s, 13.1 s, and 10.9 s. A build after one file changed takes 8.7 s, 11.1 s, and 9.5 s.](assets/build-time.svg)

| Build | Without the tools | `build-logic` | `build-logic`, tuned | Sterling `STANDARD` | Sterling `STRICT` |
|---|---|---|---|---|---|
| Fresh checkout | 14.3 s | 24.1 s | 22.7 s | 17.0 s | 17.1 s |
| Clean build, new daemon | 12.6 s | 16.7 s | 15.2 s | 15.2 s | 15.2 s |
| Clean build, warm daemon | 10.0 s | 13.1 s | 11.5 s | 10.9 s | 10.9 s |
| One file changed | 8.7 s | 11.1 s | 9.6 s | 9.5 s | 9.5 s |
| Nothing changed | 0.31 s | 0.38 s | 0.38 s | 0.37 s | 0.37 s |

With a warm daemon, Sterling adds 0.8 to 0.9 seconds to a clean build or to a
build after a one-file change, which is about 9% of PetClinic's build. A
`build-logic` convention plugin that runs the same tools at their defaults adds
2.4 to 3.1 seconds, as Sterling did up to 0.9.0. The percentage for your build
depends on how long it already takes. Without a running daemon, Sterling adds
2.5 to 2.7 seconds, because the tools start cold too. `STRICT` costs no more
than `STANDARD` on PetClinic.

## Why it costs less

Three things make the difference:

- JaCoCo instruments only the classes you compile (see
  [Coverage](coverage.md#what-the-agent-instruments)).
- SpotBugs' Java process doesn't take every CPU from tests that run at the same
  time (see [SpotBugs](spotbugs.md)).
- Error Prone stays loaded between compiles (see [Error Prone](error-prone.md)).

You can copy the first two. The tuned `build-logic` sets them as shown in
[Sterling in plain Gradle](plain-gradle.md), and gets most of the gain. Only
Sterling does the third, and its clean build is 0.6 seconds faster than the
tuned one here. The gain is bigger in a build with several modules, because each
one compiles with Error Prone.

`build-logic` costs the most on a fresh checkout, 6 to 7 seconds here, mostly
because it has to compile its Kotlin convention plugin before anything else
runs. That happens on every CI build whose runner doesn't keep a Gradle build
cache. Sterling is a published plugin, so there's nothing to compile.

In profiled clean builds with a warm daemon, SpotBugs took 1.6 s. JaCoCo's agent
made the tests 0.4 s longer, and Error Prone and NullAway made the two compiles
0.3 s longer. JaCoCo's report and verification took 0.3 s, and the formatting
check 0.1 s. SpotBugs runs at the same time as the tests, so the build takes
only 0.9 s longer, not the sum of these.

## Multi-module builds

Single-module builds like PetClinic run `spotbugsMain` once alongside the
tests, so reusing SpotBugs' worker JVM barely changes their total time. On a
multi-module build it avoids starting a cold JVM for every module.

These builds compare Sterling with SpotBugs' own runner, which starts a process
for each module, not with a `build-logic` plugin. They were measured on
[Micrometer](https://github.com/micrometer-metrics/micrometer) at commit
`5b4a46a`, where SpotBugs analyzes 38 modules:

![Median build times of Micrometer with a new SpotBugs process for each module, and with Sterling's reused workers. A clean stlLint stlBugs takes 35.4 s and 22.6 s. SpotBugs alone takes 24.1 s and 14.9 s.](assets/multi-module-build-time.svg)

| Micrometer | SpotBugs' own runner | Reused workers (max 4) | Difference |
|---|---:|---:|---:|
| Clean `stlLint stlBugs` (18 workers) | 35.4 s | 22.6 s | **-12.8 s (-36%)** |
| `spotbugsMain --rerun` (18 workers) | 24.1 s | 14.9 s | **-9.2 s (-38%)** |

The gain is bigger when modules are alike. These builds have 40 modules, each a
copy of PetClinic's 30 main Java files:

| 40 copies of PetClinic | SpotBugs' own runner | Reused workers (max 4) | Difference |
|---|---:|---:|---:|
| Clean `stlLint stlBugs` (18 workers) | 19.3 s | 9.0 s | **-10.3 s (-53%)** |
| `spotbugsMain --rerun` (18 workers) | 19.4 s | 6.2 s | **-13.2 s (-68%)** |
| `spotbugsMain --rerun` (4 workers, `--no-parallel`) | 21.6 s | 6.1 s | **-15.5 s (-72%)** |

Sterling caps these workers at **4**. Each one is a JVM with its own compiler,
analysis and garbage collection threads, so one per core would oversubscribe
the CPU, and each would analyze too few modules to make up for its startup. On
Micrometer, an early version took 16.4 s with 2 workers, 14.4 s with 4, 18.7 s
with 8 and 26.2 s with 18.

## How the builds were measured

### Spring PetClinic

- **Without the tools:** PetClinic's `build.gradle` without its Checkstyle,
  Spring Java Format, nohttp, and JaCoCo setup, with a Java 25 toolchain and the
  configuration cache on.
- **`build-logic`:** the same build with a precompiled Kotlin convention plugin
  from an included `build-logic`. The plugin contains the scripts from [Sterling
  in plain Gradle](plain-gradle.md) with the `STANDARD` settings, and a
  `stlCheck` task wired to `check`. It also turns off SpotBugs on Spring Boot's
  AOT source sets, as Sterling does. The tuned copy adds that page's JaCoCo
  `includes` and SpotBugs `jvmArgs`, and the other leaves both at their
  defaults.
- **Sterling:** the same build with the Sterling plugin applied, and one
  `gradle.properties` per profile.
- **Every copy with the tools:** every main package is `@NullMarked`, so
  NullAway checks all of them. Findings don't fail the build, so every tool runs
  to the end. Error Prone's errors are warnings, its warnings aren't errors
  (even in `STRICT`), and the coverage thresholds are 0. Every copy has the
  sources that `stlFmt` formatted.
- **The builds:** `./gradlew build --no-build-cache`. A clean build runs `clean`
  first, untimed, and a new daemon uses `--no-daemon`. A fresh checkout also
  deletes the `.gradle` and `build` directories of the project and
  `build-logic`, but keeps the downloaded dependencies and plugins in
  `~/.gradle`. Each copy has a separate Gradle daemon, warmed up by three clean
  builds, so no copy gains from another's. "One file changed" edits a private
  constant in `Owner.java`, so compilation, the tests, and every check run
  again. Docker was off, so the two Testcontainers tests were skipped.
- **The machine:** Apple M5 Pro (18 cores), macOS 27.2.1, JDK 25.0.5, and Gradle
  9.9.3, on 2026-12-12.

### Multi-module

- **Micrometer:** its own Error Prone, Spotless, Checkstyle, Spring Java Format
  and nohttp plugins were replaced with Sterling. `:docs:compileTestJava` and
  `:micrometer-samples-spring-framework6:compileTestJava` were skipped, because
  they didn't compile in this setup.
- **The runs:** each time is the median after a warmup run, of six runs for
  Micrometer's clean build, three for its `spotbugsMain`, and four for PetClinic.
- **The build:** formatting and coverage off, `errorsAsWarnings = true` for
  Error Prone and `ignoreFailures = true` for SpotBugs, so every module ran to
  completion. The build cache and the configuration cache were off, parallel
  execution was on unless noted, and `org.gradle.jvmargs` was `-Xmx3g`.
- **The machine:** Apple M5 Pro (18 cores), macOS 27.3, JDK 25.0.5, and Gradle
  9.9.4, on 2026-12-29.
