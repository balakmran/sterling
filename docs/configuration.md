# Configuring Sterling

Every setting defaults from the profile, and any of them can be set on its
own in the `sterling { }` block.

## Profile defaults

| Setting | `LENIENT` | `STANDARD` (default) | `STRICT` |
|---|---|---|---|
| `attachToCheck` | false | true | true |
| `format.enabled` | true | true | true |
| `format.style` | `GOOGLE` | `GOOGLE` | `GOOGLE` |
| `format.formatAnnotations` | false | false | false |
| `errorProne.enabled` | true | true | true |
| `errorProne.warningsAsErrors` | false | false | true |
| `errorProne.errorsAsWarnings` | true | false | false |
| `nullAway.enabled` | true | true | true |
| `nullAway.jspecifyMode` | false | false | true |
| `nullAway.requireExplicitNullMarking` | false | false | false |
| `spotbugs.enabled` | false | true | true |
| `spotbugs.effort` | `DEFAULT` | `DEFAULT` | `MAX` |
| `spotbugs.reportLevel` | `HIGH` | `MEDIUM` | `MEDIUM` |
| `coverage.enabled` | false | true | true |
| `coverage.instruction` | 0 | 80 | 95 |
| `coverage.branch` | 0 | 70 | 85 |

## What the profiles mean

- `LENIENT` still compiles with Error Prone and NullAway, but reports their
  error-level findings as warnings (`errorsAsWarnings`), so nothing new fails
  the build. It also stops `check` from running the gate. SpotBugs is off; a
  project that turns it on gets its findings as errors, which fail `stlSec`,
  since `errorsAsWarnings` covers only Error Prone and NullAway.
- `STRICT`'s `warningsAsErrors` fails compilation on any warning, javac's own
  such as `[removal]` included. It fails once the compilation has finished, so
  Error Prone and NullAway still report everything: with javac's `-Werror`,
  Error Prone stops at javac's first warning. A `-Werror` a build adds to a
  source set's compile itself, as some convention plugins do, gets the same
  treatment, and `stlInfo` names the tasks that pass it.
- NullAway is on in every profile because it does nothing until a package
  opts in (see [Null checking](nullaway.md)). Its
  JSpecify mode is on only in `STRICT`. `requireExplicitNullMarking` is off in
  all three, because turning it on fails every class in a package that isn't
  marked yet (see [Locking `main`](nullaway.md#locking-main-with-requireexplicitnullmarking)).
- SpotBugs reports medium- and high-confidence findings, SpotBugs' own
  default, and only high-confidence ones under `LENIENT` if a project turns it
  on there. No profile reports
  low-confidence findings: on Spring code they're mostly noise, such as a
  `@Bean` method declared `throws Exception` because Spring's API requires it.
  `STRICT` analyses at maximum effort.

## Choosing the profile without editing the build script

Set the `sterling.profile` Gradle property, in any case. A project keeps its
choice in `gradle.properties`, and CI can override it:

```properties title="gradle.properties"
sterling.profile=standard
```

```bash
./gradlew build -Psterling.profile=strict
```

A `profile = ...` in the build script wins over the property, so leave it out
of the script if CI should choose.

Some convention plugins, such as GradleX's build parameters, fail the build on
a `-P` name they don't declare, so `-Psterling.profile` stops at
configuration. GradleX's doesn't check `gradle.properties`: keep the profile
in the file, and have CI change that line before it builds.

## Settings

Set any setting to override that setting alone. The values below are
`STANDARD`'s defaults:

```kotlin title="build.gradle.kts"
import dev.balakmran.sterling.FormatSettings
import dev.balakmran.sterling.Profile
import dev.balakmran.sterling.SpotbugsSettings

sterling {
    profile = Profile.STANDARD          // LENIENT | STANDARD | STRICT
    attachToCheck = true                // whether check runs stlCheck

    format {
        enabled = true
        style = FormatSettings.Style.GOOGLE // GOOGLE | AOSP (4-space indentation)
        formatAnnotations = false       // true adds Spotless's formatAnnotations() step
        // ratchetFrom = "origin/main"  // unset: formats every file, not just changed ones
    }
    errorProne {
        enabled = true
        warningsAsErrors = false        // any warning fails compilation
        errorsAsWarnings = false        // reports Error Prone's errors as warnings; true in LENIENT
        disable("UnusedVariable")       // turns checks off by name
        warn("SystemOut")               // turns checks on as warnings
        error("JavaUtilDate")           // makes checks fail compilation
        // patchChecks.add("UnusedMethod") // stlFix patches these as well as the defaults
    }
    nullAway {
        enabled = true                  // needs Error Prone
        jspecifyMode = false            // also checks generics, arrays, varargs
        requireExplicitNullMarking = false // main's classes must be @NullMarked or @NullUnmarked
    }
    spotbugs {
        enabled = true
        effort = SpotbugsSettings.Effort.DEFAULT       // MIN | LESS | DEFAULT | MORE | MAX
        reportLevel = SpotbugsSettings.Confidence.MEDIUM // LOW | MEDIUM | HIGH
        excludeFilter = file("config/spotbugs-exclude.xml") // added to Sterling's
        // baselineFile = file("config/spotbugs/baseline.xml") // unset: every finding counts
    }
    coverage {
        enabled = true
        instruction = 80                // minimum percent, 0 to 100
        branch = 70                     // minimum percent, 0 to 100
        // newCodeFrom = "origin/main"  // unset: thresholds apply to the whole project; set: to lines changed since this ref
        // instructionFloor = 55        // with newCodeFrom: the whole project's minimum instruction percent
        testTasks = setOf("test", "integrationTest") // default: every Test task
        excludes.add("com/example/Legacy*") // class files to leave out
    }
}
```

`nullAway.requireExplicitNullMarking` does nothing while `nullAway.enabled` or
`errorProne.enabled` is false, and `errorProne { disable("RequireExplicitNullMarking") }`
turns it off while it's true.

A threshold or `coverage.instructionFloor` outside 0 to 100, a `coverage.testTasks` name that isn't a
`Test` task, or an unknown `sterling.profile`, fails the build with a message
naming the setting.

An empty `format.ratchetFrom` or `coverage.newCodeFrom` fails too; leave it unset to
turn it off. `newCodeFrom = null` falls back to the `sterling.coverage.newCodeFrom`
Gradle property. To ignore that property in one module, use
`newCodeFrom.convention(null)`.

`format.style`, `format.formatAnnotations` and `format.ratchetFrom` are read once, when Spotless
configures `spotlessJava`, normally after every build script has run. A
build that realises `spotlessJava` early and sets either later, in an `afterEvaluate` block for
example, fails with Gradle's "final" error rather than having the value
ignored.

In a Groovy build script, the block is the same apart from quotes:

```groovy title="build.gradle"
import dev.balakmran.sterling.Profile
import dev.balakmran.sterling.SpotbugsSettings

plugins {
    id 'java'
    id 'dev.balakmran.sterling' version '<version>'
}

sterling {
    profile = Profile.STRICT
    errorProne {
        disable('UnusedVariable')
    }
    spotbugs {
        effort = SpotbugsSettings.Effort.MAX
    }
    coverage {
        excludes.add('com/example/Legacy*')
    }
}
```

### Settings reference

| Setting | Type | Default |
|---|---|---|
| `profile` | `Profile`: `LENIENT`, `STANDARD` or `STRICT` | The `sterling.profile` property, else `STANDARD` |
| `attachToCheck` | Boolean | From the profile |
| `format.enabled` | Boolean | true |
| `format.style` | `FormatSettings.Style`: `GOOGLE` or `AOSP` | `GOOGLE` |
| `format.formatAnnotations` | Boolean | false |
| `format.ratchetFrom` | A git reference, such as `origin/main` | Unset: every file is formatted |
| `errorProne.enabled` | Boolean | true |
| `errorProne.warningsAsErrors` | Boolean | From the profile |
| `errorProne.errorsAsWarnings` | Boolean | From the profile |
| `errorProne.checks` | Map of check name to `ErrorProneSettings.Severity`: `OFF`, `WARN` or `ERROR`. The last setting for a check wins | Empty: Error Prone's own severities |
| `errorProne.disable(...)` | Sets checks to `OFF` | |
| `errorProne.warn(...)` | Sets checks to `WARN` | |
| `errorProne.error(...)` | Sets checks to `ERROR`, which is a warning while `errorsAsWarnings` is on | |
| `errorProne.patchChecks` | Set of check names `stlFix` patches; `add` appends to the defaults | `AnnotationPosition`, `EmptyBlockTag`, `MissingOverride`, `OperatorPrecedence`, `PatternMatchingInstanceof`, `UnnecessaryParentheses` |
| `nullAway.enabled` | Boolean | true (needs Error Prone) |
| `nullAway.jspecifyMode` | Boolean | From the profile |
| `nullAway.requireExplicitNullMarking` | Boolean: every top-level class in `main` must be `@NullMarked` or `@NullUnmarked`, directly or through its package or module | false in every profile |
| `spotbugs.enabled` | Boolean | From the profile |
| `spotbugs.effort` | `SpotbugsSettings.Effort`: `MIN`, `LESS`, `DEFAULT`, `MORE` or `MAX` | From the profile |
| `spotbugs.reportLevel` | `SpotbugsSettings.Confidence`: `LOW`, `MEDIUM` or `HIGH` | From the profile |
| `spotbugs.excludeFilter` | File | None |
| `spotbugs.baselineFile` | File: the known SpotBugs findings, which `stlSecBaseline` writes and `stlSec` doesn't fail on | None |
| `coverage.enabled` | Boolean | From the profile |
| `coverage.instruction` | Percent, 0 to 100 | From the profile |
| `coverage.branch` | Percent, 0 to 100 | From the profile |
| `coverage.newCodeFrom` | A git reference, such as `origin/main`: the thresholds then apply to the lines changed since its merge base with `HEAD` | The `sterling.coverage.newCodeFrom` Gradle property, else unset: the whole project is measured |
| `coverage.instructionFloor` | Percent, 0 to 100: with `newCodeFrom` set, the whole project's instruction coverage must also reach it. Without `newCodeFrom` it does nothing | Unset |
| `coverage.testTasks` | Set of `Test` task names, which `stlCheck` runs even with coverage off | Empty, meaning every `Test` task |
| `coverage.excludes` | List of class-file patterns | Empty |

## Reading the configuration as JSON

`./gradlew -q stlInfo --json` prints the same configuration as one line of
JSON per project, for scripts, CI and coding agents. `-q` leaves only the JSON
lines on standard output. Here is one, laid out for reading:

```json
{
  "schemaVersion": 1,
  "sterling": "0.8.0",
  "consoleFormat": 1,
  "project": ":",
  "profile": "STANDARD",
  "profileProperty": "standard",
  "attachToCheck": true,
  "daemonJvm": 25,
  "javaToolchain": {
    "active": true,
    "version": 25
  },
  "unsupportedPlugins": [],
  "projectDir": ".",
  "findings": "build/sterling/findings.json",
  "format": {
    "enabled": true,
    "style": "GOOGLE",
    "formatAnnotations": false,
    "ratchetFrom": null,
    "versions": {
      "google-java-format": "2.0.0",
      "spotless": "8.12.0"
    }
  },
  "errorProne": {
    "enabled": true,
    "version": "2.53.0",
    "versionSource": "sterling",
    "warningsAsErrors": false,
    "errorsAsWarnings": false,
    "disabledChecks": ["UnusedVariable"],
    "warnChecks": [],
    "errorChecks": [],
    "patchChecks": [
      "AnnotationPosition",
      "EmptyBlockTag",
      "MissingOverride",
      "OperatorPrecedence",
      "PatternMatchingInstanceof",
      "UnnecessaryParentheses"
    ]
  },
  "nullAway": {
    "enabled": true,
    "active": true,
    "version": "0.14.4",
    "versionSource": "sterling",
    "jspecify": "1.0.1",
    "jspecifySource": "sterling",
    "jspecifyMode": false,
    "requireExplicitNullMarking": false,
    "packages": {
      "total": 7,
      "nullMarked": 3,
      "nullUnmarked": 0,
      "unmarked": ["app.p4", "app.p5", "app.p6", "app.p7"]
    }
  },
  "spotbugs": {
    "enabled": true,
    "version": "4.10.5",
    "versionSource": "sterling",
    "effort": "DEFAULT",
    "reportLevel": "MEDIUM",
    "excludeFilter": null,
    "baselineFile": null,
    "reports": {
      "sarif": "build/reports/spotbugs/main.sarif",
      "xml": "build/reports/spotbugs/main.xml"
    }
  },
  "coverage": {
    "enabled": true,
    "version": "0.8.16",
    "versionSource": "sterling",
    "instruction": 80,
    "branch": 70,
    "newCodeFrom": null,
    "instructionFloor": null,
    "excludes": [],
    "testTasks": ["test"],
    "testedBy": [],
    "excludesMainClass": false,
    "reports": {
      "xml": "build/reports/jacoco/test/jacocoTestReport.xml"
    }
  }
}
```

Keys are named after the settings above. A version the project overrides
is the project's, or `null` when it declared the dependency without a
version, as through a platform. Paths are relative to the project
directory, with `/` separators; a file on another drive than the project is
given as an absolute path.

| Key | Value |
|---|---|
| `schemaVersion` | The format's version, 1 |
| `sterling` | Sterling's version |
| `consoleFormat` | The version of the [console format](tools.md#reading-sterlings-output), 1 |
| `project` | The project's path, such as `:` or `:api` |
| `profile` | The resolved profile |
| `profileProperty` | The `sterling.profile` property as given, or `null` |
| `attachToCheck` | Boolean |
| `daemonJvm` | The Java version the Gradle daemon runs on |
| `javaToolchain` | `{"active": true, "version": 25}`, or `{"active": false, "reason": "..."}` without the `java` plugin |
| `javaToolchain.active` | Boolean |
| `javaToolchain.version` | The toolchain's Java version |
| `javaToolchain.reason` | Why the Java tools aren't active |
| `unsupportedPlugins` | The IDs of the Kotlin JVM or Android plugins applied to the project, which Sterling [doesn't fully support](compatibility.md#not-supported); empty otherwise |
| `projectDir` | The project's directory relative to the root project's, or `.` for the root; absent without the `java` plugin. The findings file's paths, and the report paths, are relative to it |
| `findings` | The [findings file](tools.md#the-findings-file), relative to the project directory; absent without the `java` plugin |
| `format.enabled` | Boolean |
| `format.style` | `GOOGLE` or `AOSP` |
| `format.formatAnnotations` | Boolean |
| `format.ratchetFrom` | The git reference, or `null` |
| `format.versions` | Object |
| `format.versions.google-java-format` | Version |
| `format.versions.spotless` | Version |
| `errorProne.enabled` | Boolean |
| `errorProne.version` | Version |
| `errorProne.versionSource` | `"sterling"` for Sterling's pin, `"project"` for a [project override](tools.md#using-a-different-tool-version) |
| `errorProne.warningsAsErrors` | Boolean |
| `errorProne.errorsAsWarnings` | Boolean |
| `errorProne.disabledChecks` | Check names set to `OFF`, sorted |
| `errorProne.warnChecks` | Check names set to `WARN`, sorted |
| `errorProne.errorChecks` | Check names set to `ERROR`, sorted |
| `errorProne.patchChecks` | Check names, sorted |
| `nullAway.enabled` | Boolean |
| `nullAway.active` | Whether NullAway runs: `enabled` and Error Prone on |
| `nullAway.version` | Version |
| `nullAway.versionSource` | `"sterling"` or `"project"` |
| `nullAway.jspecify` | JSpecify's version |
| `nullAway.jspecifySource` | `"sterling"` or `"project"` |
| `nullAway.jspecifyMode` | Boolean |
| `nullAway.requireExplicitNullMarking` | Boolean: the setting's value |
| `nullAway.packages` | Main's packages and how many are marked, as `{"total": 7, "nullMarked": 3, "nullUnmarked": 0, "unmarked": [...]}`; left out without the `java` plugin or while NullAway is inactive |
| `nullAway.packages.total` | Main's packages: directories under main's source directories, outside `build/generate*`, that hold a `.java` file |
| `nullAway.packages.nullMarked` | Those whose `package-info.java` has `@NullMarked`; all of them when `module-info.java` has it, except the `@NullUnmarked` ones |
| `nullAway.packages.nullUnmarked` | Those whose `package-info.java` has `@NullUnmarked`, which wins over a `@NullMarked` module |
| `nullAway.packages.unmarked` | The sorted dotted names of the packages with neither annotation (`""` is the default package); empty when `module-info.java` has `@NullMarked` |
| `spotbugs.enabled` | Boolean |
| `spotbugs.version` | Version |
| `spotbugs.versionSource` | `"sterling"` or `"project"` |
| `spotbugs.effort` | `MIN` to `MAX` |
| `spotbugs.reportLevel` | `LOW`, `MEDIUM` or `HIGH` |
| `spotbugs.excludeFilter` | The project's filter, or `null` |
| `spotbugs.baselineFile` | The baseline's path relative to the project, or `null` |
| `spotbugs.reports` | Object; absent without the `java` plugin |
| `spotbugs.reports.sarif` | Path |
| `spotbugs.reports.xml` | Path |
| `coverage.enabled` | Boolean |
| `coverage.version` | JaCoCo's version |
| `coverage.versionSource` | `"sterling"` or `"project"` |
| `coverage.instruction` | Percent |
| `coverage.branch` | Percent |
| `coverage.newCodeFrom` | The git reference, or `null` |
| `coverage.instructionFloor` | Percent, or `null` |
| `coverage.excludes` | Class-file patterns |
| `coverage.testTasks` | The test tasks that count: the setting, or every `Test` task when it's empty; `[]` without the `java` plugin |
| `coverage.testedBy` | The paths of the [modules whose tests count here too](coverage.md#tests-in-another-module), sorted |
| `coverage.excludesMainClass` | Whether the Spring Boot main class is left out: true with the `org.springframework.boot` plugin |
| `coverage.reports` | Object; absent without the `java` plugin |
| `coverage.reports.xml` | Path |

The schema only grows within a version: a new key keeps `schemaVersion` at 1.
Removing or renaming a key, or changing a value's type, raises it, and the
release notes call it a breaking change. A reader should check
`schemaVersion` before anything else.

## Configuring the tools directly

Sterling covers the common settings. For anything else, configure the tool
through its own DSL; that configuration applies alongside Sterling's:

| Tool | DSL | Docs |
|---|---|---|
| google-java-format | `spotless { java { } }` | [Spotless Gradle plugin](https://github.com/diffplug/spotless/tree/main/plugin-gradle) |
| Error Prone, NullAway | `options.errorprone { }` on `JavaCompile` | [Gradle Error Prone plugin](https://github.com/tbroyer/gradle-errorprone-plugin) |
| SpotBugs | `spotbugs { }`, or the `spotbugsMain` task | [SpotBugs Gradle plugin](https://github.com/spotbugs/spotbugs-gradle-plugin) |
| JaCoCo | `jacoco { }`, `jacocoTestReport`, `jacocoTestCoverageVerification` | [Gradle's JaCoCo plugin](https://docs.gradle.org/current/userguide/jacoco_plugin.html) |

For example:

```kotlin title="build.gradle.kts"
import com.github.spotbugs.snom.SpotBugsTask
import net.ltgt.gradle.errorprone.errorprone

// Another Spotless step: a license header on every Java file.
spotless {
    java {
        licenseHeader("/* Copyright (C) Example Corp */")
    }
}

// NullAway: an option Sterling doesn't set, for fields a framework initialises.
tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        option(
            "NullAway:ExcludedFieldAnnotations",
            "org.springframework.beans.factory.annotation.Value",
        )
    }
}

// SpotBugs: more memory for a large codebase.
tasks.named<SpotBugsTask>("spotbugsMain") {
    maxHeapSize = "2g"
}
```

Sterling already adds Spotless's `googleJavaFormat()` step, so adding it again
fails (and `formatAnnotations()` too, with `format.formatAnnotations = true`);
add other steps instead. [Migrating to Sterling](migrating.md) covers a `build-logic` that sets these
tools up itself.

To run a tool at another version than Sterling pins, see
[Using a different tool version](tools.md#using-a-different-tool-version).
