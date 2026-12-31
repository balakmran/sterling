# Compatibility

This page lists the tool, Gradle, and Java versions each Sterling release was
tested with, and what Sterling doesn't support.

## Tool versions

| Sterling | Error Prone | NullAway | JSpecify | SpotBugs | JaCoCo | google-java-format | Spotless |
|---|---|---|---|---|---|---|---|
| [0.13.0](upgrading.md#0120-to-0130) to 0.14.0 | **2.54.0** | 0.14.4 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.12.0 |
| [0.3.0](upgrading.md#020-to-030) to 0.12.0 | **2.53.0** | **0.14.4** | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | **8.12.0** |
| 0.1.0 to 0.2.0 | 2.52.0 | 0.14.3 | 1.0.1 | 4.10.5 | 0.8.16 | 2.0.0 | 8.11.0 |

Each row covers every release that pinned the same versions, including patch
releases, with the newest first. **Bold** marks a version that changed from the
row below. The first release in a row links to the [upgrade notes](upgrading.md)
for that change. These are the versions Sterling
[pins](tools.md#pinned-tool-versions).

## Gradle and Java

This applies to every release since 0.1.0:

| | Supported | Tested |
|---|---|---|
| Gradle | 9.0 or later | 9.0.0 and the latest stable at release time |
| Project toolchain | Java 21 or later | 21 and 25 |
| Gradle daemon JVM | Java 21 or later | 21 |

Every pull request that changes the plugin is tested on Linux with both Gradle
versions and both toolchains. After the merge, `main` is tested on Windows with
Gradle 9.0.0 and Java 25. The next Gradle (a release
candidate or nightly) and the latest JDK are also tried once before each
release. Problems found there are reported, but they don't hold up a release,
which only has to pass the matrix above.

**Isolated Projects.** Since 0.4.0, Sterling is tested in a multi-module build
with `org.gradle.isolated-projects=true` on Gradle 9.7 and later, on every pull
request that changes the plugin, and it declares support on the Plugin Portal.
Gradle calls the feature incubating, so Spotless, SpotBugs, Error Prone, or
another plugin you use can still report a violation that Sterling can't fix.

**GraalVM native images.** Sterling works with GraalVM's
`org.graalvm.buildtools.native` plugin and adds nothing to the image. The gate,
`nativeCompile`, `nativeTest`, and the tracing agent (`-Pagent`) all passed on
Spring PetClinic with Oracle GraalVM 25 on 2026-12-12. That run isn't repeated
for each release. Coverage comes from the tests that run on the JVM, not from
`nativeTest`.

> [!NOTE]
> Java 17 isn't supported, because Error Prone runs inside javac and
> google-java-format runs inside the Gradle daemon. You can still ship older
> bytecode with `options.release`. Sterling's bytecode targets Java 17 so that
> it can load on an older daemon and print a clear error.

## Build time

[Performance](performance.md) has the measured build times, for one module and
for many.

## Not supported

- **Android:** Sterling configures the `java` plugin's source sets. An Android
  project doesn't have them, so Sterling does nothing there.
- **Kotlin sources:** Sterling doesn't analyze Kotlin. In a module with Kotlin
  sources, google-java-format, Error Prone, and NullAway see only the Java ones.
- **Maven:** Sterling is a Gradle plugin.

Sterling warns when it finds the Kotlin JVM plugin or an Android plugin in a
project, and `stlInfo` lists the plugin under `Not supported`
(`unsupportedPlugins` in the JSON). The warning never fails the build. It
appears when the project is configured, so you won't see it again on a
configuration cache hit.
