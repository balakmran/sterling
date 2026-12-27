# Migrating to Sterling

Sterling applies and configures Spotless, Error Prone, SpotBugs, and JaCoCo
itself. If your build already does that, you need to remove a few lines, which
the table lists. The sections after it cover the two most common starting
points: [Spring's NullAway snippet](#from-springs-nullaway-snippet) and [a
hand-written `build-logic` convention
plugin](#from-a-build-logic-convention-plugin).

## What to remove

| In your build | What happens | Instead |
|---|---|---|
| The `com.github.spotbugs` plugin | Fails, because it registers `spotbugsMain` and attaches SpotBugs to `check`, as Sterling does | Remove it. If a convention plugin has to configure SpotBugs, apply `com.github.spotbugs-base` there |
| `spotbugs { effort }` and `spotbugs { reportLevel }` | Override Sterling's profile | `sterling { spotbugs { effort; reportLevel } }` |
| `spotbugs { excludeFilter }` | [Ignored, with a warning](troubleshooting.md#an-exclude-filter-that-is-ignored), because `spotbugsMain` uses Sterling's filter | `sterling { spotbugs { excludeFilter } }`, which adds to that filter |
| `googleJavaFormat()` in `spotless { java { } }` | Fails with "Multiple steps with name 'google-java-format'" | Remove it. Sterling adds it at its pinned version |
| `palantirJavaFormat()`, `eclipse()`, or `princeOfSpace()` in `spotless { java { } }` | Runs as well as google-java-format, with a warning, and [the last one added decides the layout](troubleshooting.md#two-java-formatters-in-spotless) | Remove it and run `stlFmt`, or [keep it and turn Sterling's formatting off](formatting.md#using-another-formatter) |
| `formatAnnotations()` in `spotless { java { } }` | Works with Sterling's setup, unless you set `format.formatAnnotations = true`, which fails the same way | Keep it, or remove it to get google-java-format's layout |
| `removeUnusedImports()`, `trimTrailingWhitespace()`, and `endWithNewline()` on Java | Redundant, because google-java-format does all three | Remove them |
| Other Spotless steps, such as a license header | Work alongside Sterling's | Keep them |
| `errorprone("com.google.errorprone:error_prone_core:<version>")`, `errorprone("com.uber.nullaway:nullaway:<version>")`, and `compileOnly("org.jspecify:jspecify:<version>")` | A version that differs from Sterling's is a [project override](tools.md#using-a-different-tool-version) | Remove them, unless you want a newer version than Sterling pins |
| `options.errorprone` settings for `NullAway`, `NullAway:OnlyNullMarked`, `NullAway:JSpecifyMode`, `NullAway:CheckContracts`, `NullAway:HandleTestAssertionLibraries`, and `NullAway:CustomContractAnnotations` | Redundant or conflicting, and yours override Sterling's. A hand-written `RequireExplicitNullMarking` severity applies to every compilation, including tests, and overrides `errorsAsWarnings` | Remove them. Use `nullAway.jspecifyMode` to turn on JSpecify mode, and `nullAway.requireExplicitNullMarking` to turn on the check |
| `disableAllChecks`, and `disable("CheckName")` on `JavaCompile` | Sterling runs all of Error Prone by design | Remove `disableAllChecks`, and turn off individual checks with `errorProne { disable("CheckName") }` |
| `warn("CheckName")` and `error("CheckName")` on `JavaCompile` | Work, but an explicit `error` fails even a `LENIENT` build | `errorProne { warn("CheckName") }` and `errorProne { error("CheckName") }`, which follow `errorsAsWarnings` |
| JaCoCo `violationRules` | Add a second set of thresholds, checked by `jacocoTestCoverageVerification` | `coverage.instruction` and `coverage.branch` |
| JaCoCo class excludes | Still apply | `coverage.excludes`. You don't need it for classes from generated sources or the Spring Boot main class, which Sterling already excludes |
| `check { dependsOn(...) }` on a JaCoCo or SpotBugs task | Runs the tool a second time, because `check` already depends on `stlCheck` | Remove it |
| Test tasks wired to `jacocoTestReport` | `stlCov` runs every `Test` task and reports them together | Remove the wiring, or narrow [`coverage.testTasks`](configuration.md#coveragetesttasks) |
| Checkstyle and PMD | Not managed by Sterling | Keep them |

As with every tool, Spotless settings you set explicitly override Sterling's.
Two of them have side effects. Turning on `enforceCheck` attaches
`spotlessCheck` to `check` next to Sterling's gate. A `lineEndings` value other
than `PRESERVE` can read git settings during configuration, which prevents the
configuration cache from being reused.

## From Spring's NullAway snippet

[Spring's null-safety
guide](https://docs.spring.io/spring-framework/reference/core/null-safety.html)
shows a `JavaCompile` block that turns off everything in Error Prone except
NullAway, and the `io.spring.nullability` plugin does the same job. You can
remove both:

```kotlin title="build.gradle.kts"
// Remove: the plugin, or this block and its dependencies
plugins { id("io.spring.nullability") version "<version>" }

tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        disableAllChecks = true
        option("NullAway:OnlyNullMarked", "true")
        option("NullAway:CustomContractAnnotations", "org.springframework.lang.Contract")
        option("NullAway:JSpecifyMode", "true")
        error("NullAway")
    }
}
dependencies {
    errorprone("com.uber.nullaway:nullaway:<version>")
    errorprone("com.google.errorprone:error_prone_core:<version>")
}
```

Apply `id("dev.balakmran.sterling")` instead. This table compares what each one
sets:

| | Spring's snippet or plugin | Sterling |
|---|---|---|
| NullAway at error level, `OnlyNullMarked` | yes | yes, except in `LENIENT`, where it's a warning |
| `CustomContractAnnotations` | `org.springframework.lang.Contract` | Not needed, because NullAway honors any annotation named `Contract` |
| `CheckContracts` | plugin only | yes |
| `HandleTestAssertionLibraries` | plugin only, for tests | yes, on every compilation |
| `AcknowledgeRestrictiveAnnotations` | on, through JSpecify mode | on in `STRICT`, through JSpecify mode |
| JSpecify mode | on | `STRICT` only, or `nullAway { jspecifyMode = true }`. Spring says it's still under development, so Sterling treats it as a second step |
| All other Error Prone checks | off (`disableAllChecks`) | **On**, because Sterling runs Error Prone in full. Disable a check you aren't ready for with `errorProne { disable("CheckName") }` |
| `RequireExplicitNullMarking` | plugin turns it on, as an error on `main` | Off by default in every profile. `nullAway.requireExplicitNullMarking = true` turns it on for `main` only (see [Locking `main`](nullaway.md#locking-main-with-requireexplicitnullmarking)) |
| JSpecify annotations on the compile classpath | a dependency you add | Added to every source set's compile-only configuration |

This table compares Spring's plugin with the rest of what Sterling does:

| | Spring's plugin | Sterling |
|---|---|---|
| NullAway runs on | `main`; you turn it on for tests per task | Every source set |
| Formatting, SpotBugs, and coverage | no | yes, each with its own `enabled` flag |
| Tool versions | Defaults for Error Prone and NullAway, which you can change | [Pinned](tools.md#pinned-tool-versions) for all five tools and tested together, and [you can change them](tools.md#using-a-different-tool-version) |
| Strictness | Settings for null marking and JSpecify | One [profile](configuration.md#profile-defaults) for every tool, plus settings for each |
| Reports | Compiler output | Compiler output, plus a [findings file](tools.md#the-findings-file) for CI and agents |
| Coding agents | no | [An agent plugin](agents.md) that adopts Sterling, fixes findings, and upgrades it |
| Gradle | 8.x and 9.x | 9.0 or later |
| Leaving | Remove the plugin | Remove the plugin, or copy the scripts from [Sterling in plain Gradle](plain-gradle.md) to keep the tools |

If null checks are all you want, or you're on Gradle 8, Spring's plugin is
enough. The table describes its version 0.0.18.

Expect findings the snippet never reported, from the other Error Prone checks
and from the contract and assertion checks above. Start on `LENIENT`
(`-Psterling.profile=lenient`) and follow [Adopting
Sterling](adopting.md#a-path-for-an-existing-codebase). [NullAway with
Spring](nullaway.md#nullaway-with-spring) covers what NullAway can't see in
Spring code.

## From a build-logic convention plugin

A convention plugin in `build-logic` often sets up Spotless, SpotBugs, and
JaCoCo already. Sterling applies them itself, so a few things change:

- **Spotless:** you can keep `com.diffplug.spotless` at any version. Gradle
  loads one Spotless for the whole build script, either yours or
  [Sterling's](tools.md#pinned-tool-versions), whichever is newer. Remove
  `googleJavaFormat()` from your `spotless { java { } }` block, because Sterling
  adds it at its pinned version and a second one fails. `formatAnnotations()`
  only clashes with `format.formatAnnotations = true`.
- **SpotBugs:** remove the `com.github.spotbugs` plugin. Your `spotbugs { }`
  settings keep working, but a convention plugin that sets them has to apply
  `com.github.spotbugs-base` instead. An effort or report level set there
  overrides Sterling's profile, so prefer `sterling { spotbugs { } }` for those
  two.
- **Toolchain:** Sterling needs Java 21 or later. If a convention plugin sets
  17, [set the toolchain in the build
  script](troubleshooting.md#the-toolchain-is-below-java-21), which overrides
  it.
- **Dependency rules:** Error Prone crashes if a rule removes `failureaccess`
  from Guava. [Put it back for Error Prone
  only](troubleshooting.md#error-prone-crashes-with-noclassdeffounderror).

For example, this convention plugin:

```kotlin
import com.github.spotbugs.snom.Effort

plugins {
    java
    id("com.diffplug.spotless")
    id("com.github.spotbugs")
}

spotless {
    java {
        googleJavaFormat()
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
}

spotbugs {
    effort.set(Effort.MAX)
}
```

becomes this, and Sterling takes care of the tool versions and wiring:

```kotlin
import dev.balakmran.sterling.SpotbugsSettings

plugins {
    java
    id("dev.balakmran.sterling")
}

sterling {
    spotbugs {
        effort = SpotbugsSettings.Effort.MAX
    }
}
```

`build-logic` then depends on Sterling instead of the Spotless and SpotBugs
plugins, and projects that use the convention plugin no longer apply Sterling
themselves (see [Multi-module builds](adopting.md#multi-module-builds)):

```kotlin
// build-logic/build.gradle.kts
dependencies {
    implementation("dev.balakmran.sterling:sterling-gradle-plugin:<version>")
}
```

If the convention plugin still applies Spotless or SpotBugs, apply Sterling last
in `plugins { }`. Sterling can then detect both clashes and tell you how to fix
them. If it's applied first, the error comes from the other plugin: "Cannot add
task 'spotbugsMain'" from `com.github.spotbugs`, or "Multiple steps with name
'google-java-format'" from Spotless. You also get the Spotless error from a
`spotless { }` block in the build script, which always runs after Sterling. The
fix is the same in every case.

Once the build compiles, run `./gradlew stlInfo` and compare what Sterling
resolved with what the old setup enforced. Check the coverage thresholds in
particular: move them to `coverage.instruction` and `coverage.branch`, and set
them to where the codebase is today.

On Spring PetClinic, a clean build takes about 2 seconds less with Sterling than
with a `build-logic` convention plugin that runs the same tools at their
defaults. If Sterling lets you drop `build-logic` altogether, a fresh checkout
without a build cache also saves about 7 seconds, because there's no
`build-logic` to compile first (see [Build time](compatibility.md#build-time)).
