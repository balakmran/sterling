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
