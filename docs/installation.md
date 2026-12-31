# Installation

To see what Sterling finds in your code first, [run the trial](trial.md). It
doesn't change your build.

## Requirements

| Requirement | Details |
|---|---|
| **Java 21 or later** | Needed for both the project toolchain (Error Prone runs inside `javac`) and the Gradle daemon JVM (google-java-format runs inside it). You can pin the daemon JVM with `./gradlew updateDaemonJvm --jvm-version=21` or `25`. Sterling fails fast on older JDKs, but you can still ship Java 17 bytecode with `options.release = 17` |
| **Gradle 9.0 or later** | Sterling is a Gradle plugin, and there's no Maven version. Tested on Gradle 9.0.0 and the latest stable release with the configuration cache on (see [Compatibility](compatibility.md)) |
| **Java project** | Android projects and modules with Kotlin sources aren't supported, and Sterling warns when it finds one (see [Compatibility](compatibility.md#not-supported)) |
| **`mavenCentral()`** | Sterling downloads google-java-format, Error Prone, NullAway, JSpecify, SpotBugs, and JaCoCo from there, and skips the ones you've turned off |

## Add the plugin

<!-- x-release-please-start-version -->
```kotlin title="build.gradle.kts"
plugins {
    java
    id("dev.balakmran.sterling") version "0.14.0"
}

repositories { mavenCentral() }
```

If your build keeps its plugins in a version catalog, declare Sterling there and
use `alias(libs.plugins.sterling)` in the `plugins` block instead:

```toml title="gradle/libs.versions.toml"
[plugins]
sterling = { id = "dev.balakmran.sterling", version = "0.14.0" }
```
<!-- x-release-please-end -->

Sterling doesn't apply the `java` plugin for you. You can apply the two in
either order, and Sterling does nothing in a project without `java`. In a Groovy
build script, use `id 'dev.balakmran.sterling' version '...'`; the
`sterling { }` block is the same.

## First run

```bash
./gradlew stlInfo    # what Sterling will check, and how strictly
./gradlew stlFmt     # format every source once
./gradlew build      # compile, test, and run the gate
```

## Next steps

[A tour of Sterling](tour.md) shows the gate running on a sample service. If you
have an existing codebase, start with [Adopting Sterling](adopting.md), or with
[Migrating](migrating.md) if it already uses some of these tools. There's also
[an example Spring Boot 4
service](https://github.com/balakmran/sterling-example-spring-boot) that runs
the gate in CI and has a demo for each tool.
