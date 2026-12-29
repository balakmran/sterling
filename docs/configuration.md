# Configuration

Most settings get their default from the profile, and you can override any of
them in the `sterling { }` block.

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
  errors as warnings (`errorsAsWarnings`), so nothing new fails the build.
  `check` doesn't run the gate. SpotBugs is off. If you turn it on, its findings
  still fail `stlBugs`, because `errorsAsWarnings` covers only Error Prone and
  NullAway.
- `STRICT` turns on `warningsAsErrors`, which fails compilation on any warning,
  including javac warnings such as `[removal]`. It fails after the compilation
  has finished, so you still see every Error Prone and NullAway finding. With
  javac's `-Werror`, Error Prone stops at the first javac warning. If your build
  or a convention plugin adds `-Werror` to a source set's compile task, Sterling
  treats it the same way, and `stlInfo` lists those tasks.
- NullAway is on in every profile because it does nothing until a package opts
  in (see [NullAway](nullaway.md)). Its JSpecify mode is on only in `STRICT`.
  `requireExplicitNullMarking` is off in all three, because turning it on fails
  every class in a package that isn't marked yet (see [Locking
  `main`](nullaway.md#locking-main-with-requireexplicitnullmarking)).
- SpotBugs reports medium- and high-confidence findings, which is also its
  default, or only high-confidence ones if you turn it on in `LENIENT`. No
  profile reports low-confidence findings. On Spring code they're mostly noise,
  such as a `@Bean` method declared `throws Exception` because Spring's API
  requires it. `STRICT` analyzes at maximum effort.

## What fails the build

This table shows what each kind of finding does in each profile, with the
default settings:

| Finding | `LENIENT` | `STANDARD` (default) | `STRICT` |
|---|---|---|---|
| An Error Prone check at error level | Warns | Fails | Fails |
| An Error Prone check at warning level | Warns | Warns | Fails |
| A NullAway finding in `@NullMarked` code | Warns | Fails | Fails |
| A NullAway finding in generics, arrays or varargs (JSpecify mode) | Not checked | Not checked | Fails |
| A javac warning, such as `[removal]` | Warns | Warns | Fails |
| A file google-java-format would change | `stlCheck` fails; `build` passes | Fails | Fails |
| A SpotBugs finding at medium or high confidence | Not checked | Fails | Fails |
| Coverage below the instruction / branch thresholds | Not checked | Fails below 80% / 70% | Fails below 95% / 85% |
| A failing test | Fails | Fails | Fails |

- **Fails:** both `./gradlew build` and `./gradlew stlCheck` fail.
- **Warns:** both pass. The warning is printed and kept in the
  [findings file](tools.md#the-findings-file).
- **Not checked:** the tool, or that part of it, is off in that profile.

In `LENIENT`, `attachToCheck` is false, so `build` only compiles and runs the
tests. Run `stlCheck` for the rest.

Changing a setting changes the matching rows. `errorsAsWarnings` turns **Fails**
into **Warns** for Error Prone and NullAway, and `warningsAsErrors` turns
**Warns** into **Fails**. They can't both be on while Error Prone is on. A
severity set on `options.errorprone` doesn't follow `errorsAsWarnings` (see
[Where a value comes from](#where-a-value-comes-from)).

## Choosing the profile without editing the build script

Set the `sterling.profile` Gradle property, in upper or lower case. You can keep
the default in `gradle.properties` and override it in CI:

```properties title="gradle.properties"
sterling.profile=standard
```

```bash
./gradlew build -Psterling.profile=strict
```

A `profile = ...` in the build script overrides the property, so don't set it
there if CI should choose (see [Where a value comes
from](#where-a-value-comes-from)).

Some convention plugins, such as GradleX's build parameters, fail the build on a
`-P` name they don't declare, so `-Psterling.profile` fails at configuration.
GradleX's plugin doesn't check `gradle.properties`, so keep the profile there
and have CI change that line before it builds.

## Where a value comes from

Each setting uses the first of these that sets it:

| | Where | Example |
|---|---|---|
| 1 | `sterling { }` in the module's build script | `sterling { coverage { instruction = 60 } }` |
| 2 | `sterling { }` in a convention plugin that applies Sterling, such as one in `build-logic` | The same block, in `java-conventions.gradle.kts` |
| 3 | The profile's default (see [Profile defaults](#profile-defaults)) | `coverage.instruction` is 80 on `STANDARD` |

The build script comes first because it runs after the plugins it applies. A
setting that isn't in the profile table has a fixed default, listed under
[Settings reference](#settings-reference).

The profile works the same way, but the `sterling.profile` Gradle property comes
before the default:

| | Where | Example |
|---|---|---|
| 1 | `profile` in the module's build script | `sterling { profile = Profile.LENIENT }` |
| 2 | `profile` in a convention plugin | The same block, in `java-conventions.gradle.kts` |
| 3 | `-Psterling.profile` on the command line | `./gradlew build -Psterling.profile=strict` |
| 4 | `sterling.profile` in the Gradle user home's `gradle.properties` | `~/.gradle/gradle.properties` |
| 5 | `sterling.profile` in the root project's `gradle.properties` | `sterling.profile=lenient` |
| 6 | `STANDARD` | |

This means `-P` can't change a profile that a script sets. Gradle also never
reads a module's `gradle.properties` for this, only the root project's.
The three `newCodeFrom` settings work the same way, with one property for all of
them, `sterling.newCodeFrom`. `coverage.newCodeFrom` also has a property of its
own, `sterling.coverage.newCodeFrom`, which comes first. No other setting has a
property.

Values set through a tool's DSL don't follow this order. If you set something
there that Sterling also sets, such as `spotbugs { effort = ... }` or a check's
severity on `options.errorprone`, your value overrides Sterling's and Sterling's
settings no longer affect it. For example, a severity set on
`options.errorprone` ignores `errorsAsWarnings`. See [Configuring the tools
directly](#configuring-the-tools-directly).

## Settings

You can override each setting separately. These are the `STANDARD` defaults,
with examples for the settings that have none:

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
        // newCodeFrom = "origin/main"  // unset: every finding counts; set: those on lines changed since this ref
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
        // newCodeFrom = "origin/main"  // unset: every finding counts; set: those on code changed since this ref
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

`format.enabled`, `format.style`, `format.formatAnnotations`, and
`format.ratchetFrom` are read once, when Spotless configures `spotlessJava`,
which is normally after every build script has run. If a build realizes
`spotlessJava` earlier and then sets one of them, for example in an
`afterEvaluate` block, it fails with Gradle's "final" error. The value isn't
silently ignored.

In a Groovy build script, the block is the same apart from the quotes:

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

## Settings reference

Each setting links to an entry with its type, default, and an example.

| Setting | What it sets |
|---|---|
| [`profile`](#profile) | How strict every tool is |
| [`attachToCheck`](#attachtocheck) | Whether `check` runs the gate |
| [`format.enabled`](#formatenabled) | Whether Sterling formats Java sources |
| [`format.style`](#formatstyle) | 2- or 4-space indentation |
| [`format.formatAnnotations`](#formatformatannotations) | Spotless's annotation grouping |
| [`format.ratchetFrom`](#formatratchetfrom) | Formatting only files changed since a git reference |
| [`errorProne.enabled`](#errorproneenabled) | Whether Error Prone runs |
| [`errorProne.warningsAsErrors`](#errorpronewarningsaserrors) | Whether warnings fail compilation |
| [`errorProne.errorsAsWarnings`](#errorproneerrorsaswarnings) | Whether errors only print as warnings |
| [`errorProne.newCodeFrom`](#errorpronenewcodefrom) | Failing only on findings on changed lines |
| [`errorProne.checks`](#errorpronechecks) | Each check's severity |
| [`errorProne.disable(...)`](#errorpronedisable) | Checks to turn off |
| [`errorProne.warn(...)`](#errorpronewarn) | Checks to report as warnings |
| [`errorProne.error(...)`](#errorproneerror) | Checks that fail compilation |
| [`errorProne.patchChecks`](#errorpronepatchchecks) | The checks whose fixes `stlFix` applies |
| [`nullAway.enabled`](#nullawayenabled) | Whether NullAway runs |
| [`nullAway.jspecifyMode`](#nullawayjspecifymode) | Null checks in generics, arrays, and varargs |
| [`nullAway.requireExplicitNullMarking`](#nullawayrequireexplicitnullmarking) | Whether every class in `main` must be marked |
| [`spotbugs.enabled`](#spotbugsenabled) | Whether SpotBugs runs |
| [`spotbugs.effort`](#spotbugseffort) | How thorough the SpotBugs analysis is |
| [`spotbugs.reportLevel`](#spotbugsreportlevel) | The lowest confidence SpotBugs reports |
| [`spotbugs.newCodeFrom`](#spotbugsnewcodefrom) | Failing only on findings on changed code |
| [`spotbugs.excludeFilter`](#spotbugsexcludefilter) | Custom SpotBugs exclusions |
| [`spotbugs.baselineFile`](#spotbugsbaselinefile) | Known findings that don't fail `stlBugs` |
| [`coverage.enabled`](#coverageenabled) | Whether coverage is measured and enforced |
| [`coverage.instruction`](#coverageinstruction) | The minimum instruction coverage |
| [`coverage.branch`](#coveragebranch) | The minimum branch coverage |
| [`coverage.newCodeFrom`](#coveragenewcodefrom) | Applying the thresholds only to changed lines |
| [`coverage.instructionFloor`](#coverageinstructionfloor) | The whole project's minimum, with `newCodeFrom` |
| [`coverage.testTasks`](#coveragetesttasks) | The test tasks that count |
| [`coverage.excludes`](#coverageexcludes) | Classes to exclude |

### Top-level settings

#### `profile`

How strict every tool is. See [What the profiles mean](#what-the-profiles-mean).

- **Type:** `Profile`: `LENIENT`, `STANDARD`, or `STRICT`
- **Default:** the `sterling.profile` Gradle property, else `STANDARD`
- **Gradle property:** `sterling.profile`, in upper or lower case. A `profile`
  set in the build script overrides it
- **Example:** `sterling { profile = Profile.STRICT }`, with `import dev.balakmran.sterling.Profile`

An unknown `sterling.profile` fails the build.

#### `attachToCheck`

Whether `check`, and therefore `build`, runs `stlCheck`. When it's off, the gate
runs only when you run `stlCheck` or one of its tasks.

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` true, `STRICT` true
- **Example:** `sterling { attachToCheck = false }`

### Formatting settings

#### `format.enabled`

Whether `stlFmt` and `stlFmtCheck` format and check Java sources. When it's off,
you can configure a different Java formatter in Spotless. See [Using another
formatter](formatting.md#using-another-formatter).

- **Type:** Boolean
- **Default:** true in every profile
- **Example:** `sterling { format { enabled = false } }`

#### `format.style`

The google-java-format style. `GOOGLE` indents by 2 spaces and `AOSP` by 4. See
[Choosing a style](formatting.md#choosing-a-style).

- **Type:** `FormatSettings.Style`: `GOOGLE` or `AOSP`
- **Default:** `GOOGLE` in every profile
- **Example:** `sterling { format { style = FormatSettings.Style.AOSP } }`, with `import dev.balakmran.sterling.FormatSettings`

#### `format.formatAnnotations`

Adds Spotless's `formatAnnotations()` step, which groups type-use annotations
with the type. See [Annotations](formatting.md#annotations).

- **Type:** Boolean
- **Default:** false in every profile
- **Example:** `sterling { format { formatAnnotations = true } }`

#### `format.ratchetFrom`

Formats and checks only the files changed since a git reference, so you can
adopt formatting without touching unrelated files.

- **Type:** a git reference, such as `origin/main`
- **Default:** unset: every file is formatted
- **Example:** `sterling { format { ratchetFrom = "origin/main" } }`

An empty reference fails the build. Leave it unset to turn it off.

### Error Prone settings

#### `errorProne.enabled`

Whether Error Prone runs in every Java compilation. Turning it off also turns
off NullAway, which runs inside Error Prone. See [Error Prone](error-prone.md).

- **Type:** Boolean
- **Default:** true in every profile
- **Example:** `sterling { errorProne { enabled = false } }`

#### `errorProne.warningsAsErrors`

Fails compilation on any warning, including javac's, once the compilation has
finished.

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` false, `STRICT` true
- **Example:** `sterling { errorProne { warningsAsErrors = true } }`

It can't be on at the same time as `errorsAsWarnings` while Error Prone is on.

#### `errorProne.errorsAsWarnings`

Reports Error Prone and NullAway errors as warnings, so they don't fail
compilation. SpotBugs findings still fail `stlBugs`.

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` true, `STANDARD` false, `STRICT` false
- **Example:** `sterling { errorProne { errorsAsWarnings = true } }`

#### `errorProne.newCodeFrom`

Fails `stlLint` only on findings on code changed since the reference's merge
base with `HEAD`. It covers Error Prone, NullAway, and javac's own warnings.
Findings elsewhere are reported as warnings. See [Gating new code
only](error-prone.md#gating-new-code-only).

- **Type:** a git reference, such as `origin/main`
- **Default:** the `sterling.newCodeFrom` Gradle property, else unset: every
  finding counts
- **Gradle property:** `sterling.newCodeFrom`, which also sets it for SpotBugs and
  coverage
- **Example:** `sterling { errorProne { newCodeFrom = "origin/main" } }`

An empty reference fails the build. Leave it unset to turn it off. It has no
effect while `errorsAsWarnings` is on, as in `LENIENT`, except on a compile task
your build gives `-Werror`, or a check it makes an error in
`options.errorprone`. Without either, a reference git can't find doesn't fail.

#### `errorProne.checks`

The severity of each check, by the name Error Prone prints with each finding.
`disable`, `warn`, and `error` add to this map. See [Check
severities](error-prone.md#check-severities).

- **Type:** map of check name to `ErrorProneSettings.Severity`: `OFF`, `WARN`,
  or `ERROR`. The last setting for a check wins
- **Default:** empty: Error Prone's own severities
- **Example:** `sterling { errorProne { checks.put("SystemOut", ErrorProneSettings.Severity.WARN) } }`, with `import dev.balakmran.sterling.ErrorProneSettings`

#### `errorProne.disable(...)`

Turns checks off.

- **Type:** check names
- **Default:** none
- **Example:** `sterling { errorProne { disable("UnusedVariable") } }`

#### `errorProne.warn(...)`

Reports checks as warnings, even checks that are off by default. A warning fails
compilation only with `warningsAsErrors`.

- **Type:** check names
- **Default:** none
- **Example:** `sterling { errorProne { warn("SystemOut") } }`

#### `errorProne.error(...)`

Makes checks fail compilation. A check set to `error` is only a warning when
`errorsAsWarnings` is on.

- **Type:** check names
- **Default:** none
- **Example:** `sterling { errorProne { error("JavaUtilDate", "DefaultCharset") } }`

#### `errorProne.patchChecks`

The checks whose fixes `stlFix` applies. See [Fixing with
stlFix](error-prone.md#fixing-with-stlfix).

- **Type:** set of check names; `add` appends to the defaults
- **Default:** `AnnotationPosition`, `EmptyBlockTag`, `MissingOverride`,
  `OperatorPrecedence`, `PatternMatchingInstanceof`, `UnnecessaryParentheses`
- **Example:** `sterling { errorProne { patchChecks.add("UnusedMethod") } }`

### NullAway settings

#### `nullAway.enabled`

Whether NullAway checks `@NullMarked` code. It needs Error Prone. See
[NullAway](nullaway.md).

- **Type:** Boolean
- **Default:** true in every profile
- **Example:** `sterling { nullAway { enabled = false } }`

#### `nullAway.jspecifyMode`

Also checks nullness in generic type arguments (`List<@Nullable String>`),
arrays, and varargs. See [JSpecify mode and library
APIs](nullaway.md#jspecify-mode-and-library-apis).

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` false, `STRICT` true
- **Example:** `sterling { nullAway { jspecifyMode = true } }`

#### `nullAway.requireExplicitNullMarking`

Requires every top-level class in `main` to be `@NullMarked` or `@NullUnmarked`,
directly or through its package or module. See [Locking
`main`](nullaway.md#locking-main-with-requireexplicitnullmarking).

- **Type:** Boolean
- **Default:** false in every profile
- **Example:** `sterling { nullAway { requireExplicitNullMarking = true } }`

It does nothing if `nullAway.enabled` or `errorProne.enabled` is false. You can
also turn the check off with
`errorProne { disable("RequireExplicitNullMarking") }`.

### SpotBugs settings

#### `spotbugs.enabled`

Whether `stlBugs` runs SpotBugs on the main classes. See [SpotBugs](spotbugs.md).

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` true, `STRICT` true
- **Example:** `sterling { spotbugs { enabled = false } }`

#### `spotbugs.effort`

How thorough the analysis is. A higher effort finds more bugs and takes longer.

- **Type:** `SpotbugsSettings.Effort`: `MIN`, `LESS`, `DEFAULT`, `MORE`, or
  `MAX`
- **Default:** from the profile: `LENIENT` `DEFAULT`, `STANDARD` `DEFAULT`, `STRICT` `MAX`
- **Example:** `sterling { spotbugs { effort = SpotbugsSettings.Effort.MAX } }`, with `import dev.balakmran.sterling.SpotbugsSettings`

#### `spotbugs.reportLevel`

The lowest confidence SpotBugs reports. For example, `MEDIUM` reports medium-
and high-confidence findings.

- **Type:** `SpotbugsSettings.Confidence`: `LOW`, `MEDIUM`, or `HIGH`
- **Default:** from the profile: `LENIENT` `HIGH`, `STANDARD` `MEDIUM`, `STRICT` `MEDIUM`
- **Example:** `sterling { spotbugs { reportLevel = SpotbugsSettings.Confidence.HIGH } }`, with `import dev.balakmran.sterling.SpotbugsSettings`

#### `spotbugs.newCodeFrom`

Fails `stlBugs` only on findings on code changed since the reference's merge
base with `HEAD`. Findings elsewhere are reported as warnings. See [Gating new
code only](spotbugs.md#gating-new-code-only).

- **Type:** a git reference, such as `origin/main`
- **Default:** the `sterling.newCodeFrom` Gradle property, else unset: every
  finding counts
- **Gradle property:** `sterling.newCodeFrom`, which also sets it for Error Prone
  and coverage
- **Example:** `sterling { spotbugs { newCodeFrom = "origin/main" } }`

An empty reference fails the build. Leave it unset to turn it off.

#### `spotbugs.excludeFilter`

A SpotBugs filter file to add to Sterling's. See [Custom
exclusions](spotbugs.md#custom-exclusions).

- **Type:** file
- **Default:** none
- **Example:** `sterling { spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") } }`

#### `spotbugs.baselineFile`

A file of known SpotBugs findings. `stlBugsBaseline` writes it, and `stlBugs`
doesn't fail on the findings in it. See [SpotBugs
baseline](spotbugs.md#spotbugs-baseline).

- **Type:** file
- **Default:** none: every finding counts
- **Example:** `sterling { spotbugs { baselineFile = file("config/spotbugs/baseline.xml") } }`

### Coverage settings

#### `coverage.enabled`

Whether `stlCov` measures coverage and enforces the thresholds. When it's off,
no test task gets the JaCoCo agent, but `stlCheck` still runs the tests. See
[Coverage](coverage.md).

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` true, `STRICT` true
- **Example:** `sterling { coverage { enabled = false } }`

#### `coverage.instruction`

The minimum percentage of bytecode instructions the tests must run.

- **Type:** percent, 0 to 100
- **Default:** from the profile: `LENIENT` 0, `STANDARD` 80, `STRICT` 95
- **Example:** `sterling { coverage { instruction = 60 } }`

A value outside 0 to 100 fails the build.

#### `coverage.branch`

The minimum percentage of branches the tests must take.

- **Type:** percent, 0 to 100
- **Default:** from the profile: `LENIENT` 0, `STANDARD` 70, `STRICT` 85
- **Example:** `sterling { coverage { branch = 50 } }`

A value outside 0 to 100 fails the build.

#### `coverage.newCodeFrom`

Applies the thresholds only to lines changed since the reference's merge base
with `HEAD`, instead of to the whole project. See [New-code
coverage](coverage.md#new-code-coverage).

- **Type:** a git reference, such as `origin/main`
- **Default:** the `sterling.coverage.newCodeFrom` Gradle property, else
  `sterling.newCodeFrom`, else unset: the whole project is measured
- **Gradle property:** `sterling.coverage.newCodeFrom`, or `sterling.newCodeFrom`,
  which also sets it for Error Prone and SpotBugs
- **Example:** `sterling { coverage { newCodeFrom = "origin/main" } }`

An empty reference fails the build. Leave it unset to turn it off.
`newCodeFrom = null` falls back to the Gradle property. To ignore that property
in one module, use `newCodeFrom.convention(null)`.

#### `coverage.instructionFloor`

When `newCodeFrom` is set, the whole project's instruction coverage must also
reach this value. Without `newCodeFrom`, it does nothing. See [A floor for the
whole project](coverage.md#a-floor-for-the-whole-project).

- **Type:** percent, 0 to 100
- **Default:** unset
- **Example:** `sterling { coverage { instructionFloor = 55 } }`

A value outside 0 to 100 fails the build.

#### `coverage.testTasks`

The `Test` tasks whose coverage counts. The others run without the JaCoCo agent.
`stlCheck` runs the listed tasks even when coverage is off.

- **Type:** set of `Test` task names
- **Default:** empty, meaning every `Test` task
- **Example:** `sterling { coverage { testTasks = setOf("test", "integrationTest") } }`

A name that isn't one of the project's `Test` tasks fails the build.

#### `coverage.excludes`

Class files to exclude from coverage. See [What is left
out](coverage.md#what-coverage-excludes).

- **Type:** list of class-file patterns
- **Default:** empty
- **Example:** `sterling { coverage { excludes.add("com/example/Legacy*") } }`

## Reading the configuration as JSON

`./gradlew -q stlInfo --json` prints the same configuration as one line of JSON
per project, for scripts, CI, and coding agents. With `-q`, only the JSON goes
to standard output. This example is formatted for reading:

```json
{
  "schemaVersion": 1,
  "sterling": "0.13.0",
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
    "version": "2.54.0",
    "versionSource": "sterling",
    "warningsAsErrors": false,
    "errorsAsWarnings": false,
    "newCodeFrom": null,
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
    "newCodeFrom": null,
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

A key with the same name as a setting has its resolved value (see [Settings
reference](#settings-reference)), or `null` when it's unset.
`errorProne.patchChecks` is sorted, and `coverage.excludes` keeps the order you
set. If the project overrides a tool version, the JSON shows that version, or
`null` if the dependency was declared without one, as through a platform. Paths
are relative to the project directory, with `/` separators. A file on a
different drive from the project has an absolute path. This table describes the
other keys.

| Key | Value |
|---|---|
| `schemaVersion` | The format's version, 1 |
| `sterling` | Sterling's version |
| `consoleFormat` | The version of the [console format](tools.md#reading-sterlings-output), 1 |
| `project` | The project's path, such as `:` or `:api` |
| `profileProperty` | The `sterling.profile` property as given, or `null` |
| `daemonJvm` | The Java version the Gradle daemon runs on |
| `javaToolchain` | `{"active": true, "version": 25}`, or `{"active": false, "reason": "..."}` without the `java` plugin |
| `javaToolchain.active` | Boolean |
| `javaToolchain.version` | The toolchain's Java version |
| `javaToolchain.reason` | Why the Java tools aren't active |
| `unsupportedPlugins` | The IDs of the Kotlin JVM or Android plugins applied to the project, which Sterling [doesn't fully support](compatibility.md#not-supported). Empty if there are none |
| `projectDir` | The project's directory relative to the root project's, or `.` for the root. Paths in the findings file and the report paths are relative to it. Absent without the `java` plugin |
| `findings` | The [findings file](tools.md#the-findings-file), relative to the project directory. Absent without the `java` plugin |
| `format.versions` | Object |
| `format.versions.google-java-format` | Version |
| `format.versions.spotless` | Version |
| `errorProne.version` | Version |
| `errorProne.versionSource` | `"sterling"` for Sterling's pin, `"project"` for a [project override](tools.md#using-a-different-tool-version) |
| `errorProne.disabledChecks` | Check names set to `OFF`, sorted |
| `errorProne.warnChecks` | Check names set to `WARN`, sorted |
| `errorProne.errorChecks` | Check names set to `ERROR`, sorted |
| `nullAway.active` | Whether NullAway runs, which needs both `nullAway.enabled` and Error Prone on |
| `nullAway.version` | Version |
| `nullAway.versionSource` | `"sterling"` or `"project"` |
| `nullAway.jspecify` | JSpecify's version |
| `nullAway.jspecifySource` | `"sterling"` or `"project"` |
| `nullAway.packages` | Main's packages and how many are marked, as `{"total": 7, "nullMarked": 3, "nullUnmarked": 0, "unmarked": [...]}`. Absent without the `java` plugin or when NullAway is inactive |
| `nullAway.packages.total` | The number of main packages, which are directories under main's source directories, outside `build/generate*`, that contain a `.java` file |
| `nullAway.packages.nullMarked` | The number with `@NullMarked` in `package-info.java`. If `module-info.java` has it, all of them count except the `@NullUnmarked` ones |
| `nullAway.packages.nullUnmarked` | The number with `@NullUnmarked` in `package-info.java`, which overrides a `@NullMarked` module |
| `nullAway.packages.unmarked` | The dotted names of the packages with neither annotation, sorted (`""` is the default package). Empty when `module-info.java` has `@NullMarked` |
| `spotbugs.version` | Version |
| `spotbugs.versionSource` | `"sterling"` or `"project"` |
| `spotbugs.reports` | Object. Absent without the `java` plugin |
| `spotbugs.reports.sarif` | Path |
| `spotbugs.reports.xml` | Path |
| `coverage.version` | JaCoCo's version |
| `coverage.versionSource` | `"sterling"` or `"project"` |
| `coverage.testTasks` | The test tasks that count, which is every `Test` task when the setting is empty. `[]` without the `java` plugin |
| `coverage.testedBy` | The paths of the [modules whose tests count here too](coverage.md#tests-in-another-module), sorted |
| `coverage.excludesMainClass` | Whether the Spring Boot main class is excluded, which is true with the `org.springframework.boot` plugin |
| `coverage.reports` | Object. Absent without the `java` plugin |
| `coverage.reports.xml` | Path |

Within a schema version, keys are only added. Removing or renaming a key, or
changing a value's type, raises `schemaVersion`, and the release notes call it a
breaking change. Check `schemaVersion` before you read anything else. The JSON
Schema for version 1 is
[`stl-info.v1.schema.json`](schemas/stl-info.v1.schema.json); a reader should
ignore keys it doesn't know.

## Configuring the tools directly

Sterling covers the common settings. For anything else, use the tool's DSL,
which works alongside Sterling's configuration:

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

// NullAway: an option Sterling doesn't set, for fields a framework initializes.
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
fails. The same goes for `formatAnnotations()` when
`format.formatAnnotations = true`. If a `build-logic` convention plugin already
sets up these tools, see [Migrating to Sterling](migrating.md).

To use a different version of a tool, see
[Using a different tool version](tools.md#using-a-different-tool-version).
