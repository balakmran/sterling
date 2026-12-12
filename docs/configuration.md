# Configuring Sterling

Most settings default from the profile, and any of them can be set on its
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
  project that turns it on gets its findings as errors, which fail `stlBugs`,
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

## What fails the build

What each kind of finding does on each profile, with no setting changed:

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
- **Not checked:** the tool, or that part of it, is off on that profile.

`LENIENT` doesn't run the gate from `check` (`attachToCheck` is false), so
`build` only compiles and runs the tests; run `stlCheck` for the rest.
A setting changed on its own changes its rows: `errorsAsWarnings` turns
**Fails** into **Warns** for Error Prone and NullAway, `warningsAsErrors`
turns **Warns** into **Fails**, and the two can't both be on while Error
Prone is. A severity set on `options.errorprone` doesn't follow
`errorsAsWarnings` (see [Where a value comes from](#where-a-value-comes-from)).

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
of the script if CI should choose (see
[Where a value comes from](#where-a-value-comes-from)).

Some convention plugins, such as GradleX's build parameters, fail the build on
a `-P` name they don't declare, so `-Psterling.profile` stops at
configuration. GradleX's doesn't check `gradle.properties`: keep the profile
in the file, and have CI change that line before it builds.

## Where a value comes from

Each setting takes the first of these that sets it:

| | Where | Example |
|---|---|---|
| 1 | `sterling { }` in the module's build script | `sterling { coverage { instruction = 60 } }` |
| 2 | `sterling { }` in a convention plugin that applies Sterling, such as one in `build-logic` | The same block, in `java-conventions.gradle.kts` |
| 3 | The profile's default (see [Profile defaults](#profile-defaults)) | `coverage.instruction` is 80 on `STANDARD` |

The build script comes first because it runs after the plugins it applies. A
setting not in the profile table has a fixed default instead, given in its
entry under [Settings reference](#settings-reference).

The profile is chosen the same way, with the `sterling.profile` Gradle
property before the default:

| | Where | Example |
|---|---|---|
| 1 | `profile` in the module's build script | `sterling { profile = Profile.LENIENT }` |
| 2 | `profile` in a convention plugin | The same block, in `java-conventions.gradle.kts` |
| 3 | `-Psterling.profile` on the command line | `./gradlew build -Psterling.profile=strict` |
| 4 | `sterling.profile` in the Gradle user home's `gradle.properties` | `~/.gradle/gradle.properties` |
| 5 | `sterling.profile` in the root project's `gradle.properties` | `sterling.profile=lenient` |
| 6 | `STANDARD` | |

So `-P` can't change a profile a script sets, and a module's own
`gradle.properties` is never read: of the project files, Gradle reads only
the root's. `coverage.newCodeFrom` works the same way, with the
`sterling.coverage.newCodeFrom` property. No other setting has a property.

A tool's own DSL is outside this order. A value you set there that Sterling
also sets, such as `spotbugs { effort = ... }` or a check's severity on
`options.errorprone`, wins over Sterling's, and Sterling's settings no longer
reach it: a severity set on `options.errorprone` ignores `errorsAsWarnings`,
for example. See [Configuring the tools directly](#configuring-the-tools-directly).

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

`format.enabled`, `format.style`, `format.formatAnnotations` and `format.ratchetFrom` are read once,
when Spotless configures `spotlessJava`, normally after every build script has run. A
build that realises `spotlessJava` early and sets one of them later, in an `afterEvaluate` block for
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

## Settings reference

Every setting, and what it sets. Each links to its entry below, with its
type, default and an example.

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
| [`errorProne.checks`](#errorpronechecks) | Each check's severity |
| [`errorProne.disable(...)`](#errorpronedisable) | Checks to turn off |
| [`errorProne.warn(...)`](#errorpronewarn) | Checks to report as warnings |
| [`errorProne.error(...)`](#errorproneerror) | Checks that fail compilation |
| [`errorProne.patchChecks`](#errorpronepatchchecks) | The checks whose fixes `stlFix` applies |
| [`nullAway.enabled`](#nullawayenabled) | Whether NullAway runs |
| [`nullAway.jspecifyMode`](#nullawayjspecifymode) | Null checks in generics, arrays and varargs |
| [`nullAway.requireExplicitNullMarking`](#nullawayrequireexplicitnullmarking) | Whether every class in `main` must be marked |
| [`spotbugs.enabled`](#spotbugsenabled) | Whether SpotBugs runs |
| [`spotbugs.effort`](#spotbugseffort) | How hard SpotBugs looks |
| [`spotbugs.reportLevel`](#spotbugsreportlevel) | The lowest confidence SpotBugs reports |
| [`spotbugs.excludeFilter`](#spotbugsexcludefilter) | Your own SpotBugs exclusions |
| [`spotbugs.baselineFile`](#spotbugsbaselinefile) | Known findings that don't fail `stlBugs` |
| [`coverage.enabled`](#coverageenabled) | Whether coverage is measured and enforced |
| [`coverage.instruction`](#coverageinstruction) | The minimum instruction coverage |
| [`coverage.branch`](#coveragebranch) | The minimum branch coverage |
| [`coverage.newCodeFrom`](#coveragenewcodefrom) | Holding only changed lines to the thresholds |
| [`coverage.instructionFloor`](#coverageinstructionfloor) | The whole project's minimum, with `newCodeFrom` |
| [`coverage.testTasks`](#coveragetesttasks) | The test tasks that count |
| [`coverage.excludes`](#coverageexcludes) | Classes to leave out |

### Top-level settings

#### `profile`

How strict every tool is. See [What the profiles mean](#what-the-profiles-mean).

- **Type:** `Profile`: `LENIENT`, `STANDARD` or `STRICT`
- **Default:** the `sterling.profile` Gradle property, else `STANDARD`
- **Gradle property:** `sterling.profile`, in any case; a `profile` set in the
  build script wins over it
- **Example:** `sterling { profile = Profile.STRICT }`, with `import dev.balakmran.sterling.Profile`

An unknown `sterling.profile` fails the build.

#### `attachToCheck`

Whether `check`, and so `build`, runs `stlCheck`. Off, the gate runs only when
you run `stlCheck` or one of its tasks.

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` true, `STRICT` true
- **Example:** `sterling { attachToCheck = false }`

### Formatting settings

#### `format.enabled`

Whether `stlFmt` and `stlFmtCheck` format and check Java sources. When false,
Spotless's Java format is yours to configure. See
[Using another formatter](formatting.md#using-another-formatter).

- **Type:** Boolean
- **Default:** true in every profile
- **Example:** `sterling { format { enabled = false } }`

#### `format.style`

google-java-format's style: `GOOGLE` indents by 2 spaces, `AOSP` by 4. See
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

Formats and checks only the files changed since a git reference, to adopt
formatting without touching unrelated files.

- **Type:** a git reference, such as `origin/main`
- **Default:** unset: every file is formatted
- **Example:** `sterling { format { ratchetFrom = "origin/main" } }`

An empty reference fails the build; leave it unset to turn it off.

### Error Prone settings

#### `errorProne.enabled`

Whether Error Prone runs in every Java compilation. Off, NullAway is off too,
since it runs inside Error Prone. See [Error Prone](error-prone.md).

- **Type:** Boolean
- **Default:** true in every profile
- **Example:** `sterling { errorProne { enabled = false } }`

#### `errorProne.warningsAsErrors`

Fails compilation on any warning, javac's own included, once the compilation
has finished.

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` false, `STRICT` true
- **Example:** `sterling { errorProne { warningsAsErrors = true } }`

It can't be on together with `errorsAsWarnings` while Error Prone is on.

#### `errorProne.errorsAsWarnings`

Reports Error Prone's and NullAway's errors as warnings, so they don't fail
compilation. SpotBugs findings still fail `stlBugs`.

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` true, `STANDARD` false, `STRICT` false
- **Example:** `sterling { errorProne { errorsAsWarnings = true } }`

#### `errorProne.checks`

Each check's severity, by the name Error Prone prints with each finding.
`disable`, `warn` and `error` fill it. See [Check
severities](error-prone.md#check-severities).

- **Type:** map of check name to `ErrorProneSettings.Severity`: `OFF`, `WARN` or
  `ERROR`. The last setting for a check wins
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

Makes checks fail compilation. A check set to `error` is a warning while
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
arrays and varargs. See [JSpecify mode and library
APIs](nullaway.md#jspecify-mode-and-library-apis).

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` false, `STRICT` true
- **Example:** `sterling { nullAway { jspecifyMode = true } }`

#### `nullAway.requireExplicitNullMarking`

Every top-level class in `main` must be `@NullMarked` or `@NullUnmarked`,
directly or through its package or module. See [Locking
`main`](nullaway.md#locking-main-with-requireexplicitnullmarking).

- **Type:** Boolean
- **Default:** false in every profile
- **Example:** `sterling { nullAway { requireExplicitNullMarking = true } }`

It does nothing while `nullAway.enabled` or `errorProne.enabled` is false, and
`errorProne { disable("RequireExplicitNullMarking") }` turns it off while it's
true.

### SpotBugs settings

#### `spotbugs.enabled`

Whether `stlBugs` runs SpotBugs on the main classes. See [SpotBugs](spotbugs.md).

- **Type:** Boolean
- **Default:** from the profile: `LENIENT` false, `STANDARD` true, `STRICT` true
- **Example:** `sterling { spotbugs { enabled = false } }`

#### `spotbugs.effort`

How hard SpotBugs looks: more effort finds more and takes longer.

- **Type:** `SpotbugsSettings.Effort`: `MIN`, `LESS`, `DEFAULT`, `MORE` or `MAX`
- **Default:** from the profile: `LENIENT` `DEFAULT`, `STANDARD` `DEFAULT`, `STRICT` `MAX`
- **Example:** `sterling { spotbugs { effort = SpotbugsSettings.Effort.MAX } }`, with `import dev.balakmran.sterling.SpotbugsSettings`

#### `spotbugs.reportLevel`

The lowest confidence SpotBugs reports: `MEDIUM` reports medium- and
high-confidence findings.

- **Type:** `SpotbugsSettings.Confidence`: `LOW`, `MEDIUM` or `HIGH`
- **Default:** from the profile: `LENIENT` `HIGH`, `STANDARD` `MEDIUM`, `STRICT` `MEDIUM`
- **Example:** `sterling { spotbugs { reportLevel = SpotbugsSettings.Confidence.HIGH } }`, with `import dev.balakmran.sterling.SpotbugsSettings`

#### `spotbugs.excludeFilter`

A SpotBugs filter file of your own, added to Sterling's. See [Custom
exclusions](spotbugs.md#custom-exclusions).

- **Type:** file
- **Default:** none
- **Example:** `sterling { spotbugs { excludeFilter = file("config/spotbugs-exclude.xml") } }`

#### `spotbugs.baselineFile`

The known SpotBugs findings, which `stlBugsBaseline` writes and `stlBugs` doesn't
fail on. See [SpotBugs baseline](spotbugs.md#spotbugs-baseline).

- **Type:** file
- **Default:** none: every finding counts
- **Example:** `sterling { spotbugs { baselineFile = file("config/spotbugs/baseline.xml") } }`

### Coverage settings

#### `coverage.enabled`

Whether `stlCov` measures coverage and enforces the thresholds. Off, no test
task gets the JaCoCo agent, but `stlCheck` still runs the tests. See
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

Applies the thresholds to the lines changed since the reference's merge base
with `HEAD`, rather than to the whole project. See [New-code
coverage](coverage.md#new-code-coverage).

- **Type:** a git reference, such as `origin/main`
- **Default:** the `sterling.coverage.newCodeFrom` Gradle property, else unset:
  the whole project is measured
- **Gradle property:** `sterling.coverage.newCodeFrom`
- **Example:** `sterling { coverage { newCodeFrom = "origin/main" } }`

An empty reference fails the build; leave it unset to turn it off.
`newCodeFrom = null` falls back to the Gradle property. To ignore that property
in one module, use `newCodeFrom.convention(null)`.

#### `coverage.instructionFloor`

With `newCodeFrom` set, the whole project's instruction coverage must also
reach this. Without `newCodeFrom` it does nothing. See [A floor for the whole
project](coverage.md#a-floor-for-the-whole-project).

- **Type:** percent, 0 to 100
- **Default:** unset
- **Example:** `sterling { coverage { instructionFloor = 55 } }`

A value outside 0 to 100 fails the build.

#### `coverage.testTasks`

The `Test` tasks whose coverage counts; the others run without the JaCoCo
agent. `stlCheck` runs them even with coverage off.

- **Type:** set of `Test` task names
- **Default:** empty, meaning every `Test` task
- **Example:** `sterling { coverage { testTasks = setOf("test", "integrationTest") } }`

A name that isn't one of the project's `Test` tasks fails the build.

#### `coverage.excludes`

Class files to leave out of coverage. See [What is left
out](coverage.md#what-is-left-out).

- **Type:** list of class-file patterns
- **Default:** empty
- **Example:** `sterling { coverage { excludes.add("com/example/Legacy*") } }`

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

A key named after a setting holds its resolved value, as the
[settings reference](#settings-reference) describes it, or `null` while it's
unset. `errorProne.patchChecks` is sorted; `coverage.excludes` keeps the order
it was set in. The table gives every other key. A version the
project overrides is the project's, or `null` when it declared the dependency
without a version, as through a platform. Paths are relative to the project
directory, with `/` separators; a file on another drive than the project is
given as an absolute path.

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
| `unsupportedPlugins` | The IDs of the Kotlin JVM or Android plugins applied to the project, which Sterling [doesn't fully support](compatibility.md#not-supported); empty otherwise |
| `projectDir` | The project's directory relative to the root project's, or `.` for the root; absent without the `java` plugin. The findings file's paths, and the report paths, are relative to it |
| `findings` | The [findings file](tools.md#the-findings-file), relative to the project directory; absent without the `java` plugin |
| `format.versions` | Object |
| `format.versions.google-java-format` | Version |
| `format.versions.spotless` | Version |
| `errorProne.version` | Version |
| `errorProne.versionSource` | `"sterling"` for Sterling's pin, `"project"` for a [project override](tools.md#using-a-different-tool-version) |
| `errorProne.disabledChecks` | Check names set to `OFF`, sorted |
| `errorProne.warnChecks` | Check names set to `WARN`, sorted |
| `errorProne.errorChecks` | Check names set to `ERROR`, sorted |
| `nullAway.active` | Whether NullAway runs: `enabled` and Error Prone on |
| `nullAway.version` | Version |
| `nullAway.versionSource` | `"sterling"` or `"project"` |
| `nullAway.jspecify` | JSpecify's version |
| `nullAway.jspecifySource` | `"sterling"` or `"project"` |
| `nullAway.packages` | Main's packages and how many are marked, as `{"total": 7, "nullMarked": 3, "nullUnmarked": 0, "unmarked": [...]}`; left out without the `java` plugin or while NullAway is inactive |
| `nullAway.packages.total` | Main's packages: directories under main's source directories, outside `build/generate*`, that hold a `.java` file |
| `nullAway.packages.nullMarked` | Those whose `package-info.java` has `@NullMarked`; all of them when `module-info.java` has it, except the `@NullUnmarked` ones |
| `nullAway.packages.nullUnmarked` | Those whose `package-info.java` has `@NullUnmarked`, which wins over a `@NullMarked` module |
| `nullAway.packages.unmarked` | The sorted dotted names of the packages with neither annotation (`""` is the default package); empty when `module-info.java` has `@NullMarked` |
| `spotbugs.version` | Version |
| `spotbugs.versionSource` | `"sterling"` or `"project"` |
| `spotbugs.reports` | Object; absent without the `java` plugin |
| `spotbugs.reports.sarif` | Path |
| `spotbugs.reports.xml` | Path |
| `coverage.version` | JaCoCo's version |
| `coverage.versionSource` | `"sterling"` or `"project"` |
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
