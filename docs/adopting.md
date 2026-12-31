# Adopting Sterling

To see what Sterling finds before you change anything, [run the
trial](trial.md).

## Gate only new code

If the code already has more findings than you can fix up front, start here.
With a git reference in the `sterling.newCodeFrom` property, `STANDARD` passes on
the code you have and fails on what you add to it:

```properties title="gradle.properties"
sterling.newCodeFrom=origin/main
```

You can also pass it only in CI, with
[`-Psterling.newCodeFrom=origin/main`](ci.md#checking-only-what-a-pull-request-changes).

Only findings on [changed code](error-prone.md#gating-new-code-only) fail
`stlLint` and `stlBugs`, and the coverage thresholds apply only to the changed
lines. You don't need `LENIENT`, a SpotBugs baseline, or today's coverage
figures. Every other finding is still reported as a warning, and is in the
[findings file](tools.md#the-findings-file) with `newCode` set to `false`.

- **Merge the reformat first.** A reformatted line counts as changed, so do
  [one of these](#reformatting-and-first-findings) in a pull request of its own
  before you set the property. Do the same with a large `stlFix`. With a
  [ratchet](#ratchet) instead, the first edit to a file reformats all of it, so
  every old finding on a reformatted line counts as new. `stlFmt stlCheck` can
  still pass in that build and fail in the next one.
- **On `main` nothing is new,** because `main` is compared with itself. The gate
  passes there, except for formatting and code that doesn't compile.
- **A change can break a line it doesn't touch,** and that finding doesn't fail.
  Run the [whole gate on a schedule](ci.md#checking-only-what-a-pull-request-changes)
  to see those.

To gate only some tools this way, set
[`errorProne.newCodeFrom`](configuration.md#errorpronenewcodefrom),
[`spotbugs.newCodeFrom`](configuration.md#spotbugsnewcodefrom), or
[`coverage.newCodeFrom`](configuration.md#coveragenewcodefrom) in the build
script instead. The property doesn't change formatting, which has
[`format.ratchetFrom`](#ratchet).

You can fix the old findings whenever you like. When none are left, remove the
property.

## A path for an existing codebase

This path fixes what's there instead. Each step is one pull request, and `main`
stays green throughout:

1. **Start on `LENIENT` and take inventory.** Set `sterling.profile=lenient` in
   `gradle.properties`. `check` then skips the gate, and Error Prone and
   NullAway errors print as warnings, so nothing new fails `build`. Run
   `./gradlew stlLint --continue` to write what they report to each module's
   [findings file](tools.md#the-findings-file). On `STANDARD`, a compile error
   in one module skips every module that depends on it, even with `--continue`,
   so you wouldn't see their findings until you fixed it.
2. **Reformat, or ratchet.** Run `stlFmt` once, switch to `AOSP`, or format only
   changed files with a ratchet (see
   [Reformatting and first findings](#reformatting-and-first-findings)).
3. **Clear the Error Prone findings.** Fix what `stlLint` reported, starting
   with `stlFix`, or disable individual checks by name while you work through
   them.
4. **Switch to `STANDARD`.** Remove `sterling.profile=lenient` so SpotBugs and
   coverage join the gate:
    - **Coverage:** set `coverage.newCodeFrom = "origin/main"` to apply the 80%
      / 70% thresholds only to [new code](coverage.md#new-code-coverage). You
      can also set `coverage.instruction` and `coverage.branch` to today's
      figures and raise them over time.
    - **SpotBugs:** if there are too many findings to fix up front, take a
      [baseline](spotbugs.md#spotbugs-baseline) so only new ones fail.
    - **Integration tests:** `stlCheck` and `check` run every `Test` task, even
      when [coverage](coverage.md) is off. Try it first somewhere those tests
      can run, for example with Docker for Testcontainers.
5. **Mark packages `@NullMarked` gradually.** [NullAway](nullaway.md) checks
   only marked packages. Mark a few leaf packages per pull request, or let the
   [agent plugin](agents.md)'s `null-mark-packages` skill do it in batches of
   five. `stlInfo` shows your progress, and `./gradlew -q stlInfo --json` lists
   the unmarked packages under `nullAway.packages.unmarked`. When none are left,
   set
   [`nullAway.requireExplicitNullMarking = true`](nullaway.md#locking-main-with-requireexplicitnullmarking)
   to keep it that way.
6. **Move to `STRICT`.** Switch when the codebase is clean, or enforce it only
   [in CI](ci.md#a-stricter-profile-in-ci) with `-Psterling.profile=strict`.

## Reformatting and first findings

Sterling enforces google-java-format 2.0, which indents by 2 and formats some
code differently from 1.x. You can adopt it in three ways.

### Reformat once

This is the default. One commit reformats every file, and `git blame` skips it:

```bash
./gradlew stlFmt
git commit -am "style: reformat with google-java-format 2.0"
git rev-parse HEAD >> .git-blame-ignore-revs
git config blame.ignoreRevsFile .git-blame-ignore-revs
```

### AOSP style

If your codebase already indents by 4, use the same formatter with 4-space
indentation. The reformat is much smaller:

```kotlin title="build.gradle.kts"
import dev.balakmran.sterling.FormatSettings

sterling {
    format { style = FormatSettings.Style.AOSP }
}
```

### Ratchet

With a ratchet, `stlFmtCheck` and `stlFmt` cover only files that differ from a
git reference. Other files keep their layout until someone edits them:

```kotlin title="build.gradle.kts"
sterling {
    format { ratchetFrom = "origin/main" }
}
```

> [!WARNING]
> Spotless compares each file with the merge base of `HEAD` and the reference,
> not with the reference's tip, so later commits on `main` don't count. The
> reference must exist locally. In a shallow CI checkout, Spotless fails with a
> "No such reference" error or can't find the merge base. Fetch the full history
> (`fetch-depth: 0` with `actions/checkout`), or fetch the branch with its
> history before the build:
>
> ```bash
> git fetch --unshallow origin main
> ```

A ratchet skips files in git submodules, even when a source directory is in one:
Spotless compares only the main repository's files.

You can combine AOSP style with a ratchet. To drop either one later, remove the
setting and run `stlFmt` once, as in the first option.

Error Prone will probably report findings on the first run. You can fix them,
[suppress a single finding](tools.md#suppressing-one-finding), or turn off
individual checks with `errorProne { disable("CheckName") }` while you work
through them.

## Already applying Spotless, SpotBugs, or NullAway

If your build already sets up these tools, you need to remove a few lines first.
Otherwise Sterling fails with a message about each one. [Migrating to
Sterling](migrating.md) lists them, both for Spring's NullAway snippet and for a
hand-written `build-logic` convention plugin.

## Dependency verification

If your build has a `gradle/verification-metadata.xml`, it fails at
configuration once you add Sterling, because Sterling's jar and the tools'
plugins aren't in the file. Add them, then review the diff:

```bash
./gradlew --write-verification-metadata pgp,sha256 --export-keys spotlessJava help
```

This command makes Gradle resolve every configuration, so it also lists tools
that Sterling adds only when a task needs them, such as Error Prone and
SpotBugs. google-java-format isn't in a configuration that Gradle can list, so
the command also runs `spotlessJava`, which downloads it. That task changes no
sources. `--export-keys` updates the keyring stored next to the file, for
builds that turn key servers off. Run the command again after each Sterling
upgrade.

## Multi-module builds

Put Sterling in a convention plugin so that every module gets the same version
and settings. To share it across repositories instead, publish it as a [company
plugin](platform-teams.md). This example uses an included build named
`build-logic`:

```kotlin
// settings.gradle.kts
pluginManagement { includeBuild("build-logic") }
include("orders", "billing")
```

```kotlin
// build-logic/build.gradle.kts
plugins { `kotlin-dsl` }

repositories { gradlePluginPortal() }

dependencies {
    implementation("dev.balakmran.sterling:sterling-gradle-plugin:<version>")
}
```

An included build can't see the version catalog of the build that includes it.
To keep the version in the root's catalog, import it in `build-logic`:

```kotlin
// build-logic/settings.gradle.kts
dependencyResolutionManagement {
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}
```

```toml
# gradle/libs.versions.toml
[versions]
sterling = "<version>"

[libraries]
sterling-gradle-plugin = { module = "dev.balakmran.sterling:sterling-gradle-plugin", version.ref = "sterling" }
```

`build-logic/build.gradle.kts` can then use
`implementation(libs.sterling.gradle.plugin)`.

```kotlin
// build-logic/src/main/kotlin/java-conventions.gradle.kts
plugins {
    java
    id("dev.balakmran.sterling")
}

repositories { mavenCentral() }

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

sterling {
    errorProne { disable("UnusedVariable") }
}
```

Load the convention plugin once for all modules, in the root build script:

```kotlin
// build.gradle.kts
plugins { id("java-conventions") apply false }
```

Without that line, the build works only until a module adds another plugin, such
as Spring Boot. Gradle then loads Sterling's tools twice, and Spotless [fails on
the mismatch](troubleshooting.md#spotless-cant-set-the-property-taskservice).

Each module applies the convention plugin and can override any setting:

```kotlin
// billing/build.gradle.kts
plugins { id("java-conventions") }

sterling { coverage { instruction = 60 } }
```

If a module adopts Sterling later than the others, set its profile in its build
script:

```kotlin
// legacy/build.gradle.kts
import dev.balakmran.sterling.Profile

plugins { id("java-conventions") }

sterling { profile = Profile.LENIENT }
```

> [!NOTE]
> Setting `sterling.profile` in a module's `gradle.properties` has no effect.
> Gradle reads that property only from the root's `gradle.properties`, `-P`, and
> the Gradle user home. A `profile` set in the script also overrides
> `-Psterling.profile=strict`, so a CI run on `STRICT` leaves that module on
> `LENIENT` (see [Where a value comes
> from](configuration.md#where-a-value-comes-from)).

For a SpotBugs [baseline](spotbugs.md#spotbugs-baseline), set
`spotbugs.baselineFile` once in the convention plugin and run
`./gradlew stlBugsBaseline` from the root. `file(...)` resolves in each module,
so each one gets a `config/spotbugs/baseline.xml`. The file is empty in a module
without findings, because `spotbugsMain` needs it to exist once the setting
points to it. A module without classes doesn't get one, so run `stlBugsBaseline`
there again when it gets its first classes. Commit all the files.

From the root, `./gradlew stlCheck` runs every module's gate and
`./gradlew stlInfo` prints each module's settings. Coverage is measured and
checked per module. If one module's tests cover another, add it to
[`sterlingTestedBy`](coverage.md#tests-in-another-module). For a single combined
report, use Gradle's `jacoco-report-aggregation` plugin. Sterling doesn't check
that report.

## Spring Boot

Apply Sterling next to the Spring Boot plugin. It doesn't need anything else.
Tests rarely run the application class's `main` method, so Sterling excludes the
main class from coverage, along with classes compiled from generated sources
(see [Coverage](coverage.md)). Integration test suites count towards coverage
too. For NullAway on Spring code, see [NullAway with
Spring](nullaway.md#nullaway-with-spring).

- **Your service runs on Java 17.** Spring Boot 4 supports Java 17, but Sterling
  needs a Java 21 or later toolchain. Compile with 21 and set
  `options.release = 17`, and the service still runs on a Java 17 JVM (see
  [the toolchain is below Java
  21](troubleshooting.md#the-toolchain-is-below-java-21)). Gradle then runs your
  tests on the toolchain's JDK, not on 17.
- **Your code is indented by 4 spaces.** Set [AOSP style](#aosp-style) before the
  first `stlFmt`. The reformat is much smaller.
- **You use Spring's `io.spring.nullability` plugin.** Sterling replaces it (see
  [From Spring's NullAway
  snippet](migrating.md#from-springs-nullaway-snippet)).

[sterling-example-spring-boot](https://github.com/balakmran/sterling-example-spring-boot)
is a Spring Boot 4 service with Lombok, MapStruct, an OpenAPI-generated API, and
an integration test suite. Its Sterling setup is only the plugin, a coverage
threshold, and explicit null marking.

## Running the gate before you push

To check formatting before every commit and run the whole gate before every
push, add this `.pre-commit-config.yaml` for
[prek](https://github.com/j178/prek) or pre-commit:

```yaml title=".pre-commit-config.yaml"
repos:
  - repo: local
    hooks:
      - id: stl-fmt-check
        name: Check formatting
        entry: ./gradlew stlFmtCheck -q
        language: system
        pass_filenames: false
        stages: [pre-commit]
      - id: stl-check
        name: Run the Sterling gate
        entry: ./gradlew stlCheck -q
        language: system
        pass_filenames: false
        stages: [pre-push]
```

```bash
prek install --hook-type pre-commit --hook-type pre-push
```

To make [Claude Code](https://claude.com/claude-code) format and lint whenever
it finishes a turn, add a `Stop` hook to `.claude/settings.json`:

```json
{
  "hooks": {
    "Stop": [
      {
        "hooks": [{ "type": "command", "command": "./gradlew stlFmt stlLint -q" }]
      }
    ]
  }
}
```

## Using an unreleased build

Clone Sterling next to your project and include its build in your project's
`settings.gradle.kts`:

```kotlin title="settings.gradle.kts"
pluginManagement {
    includeBuild("../sterling")
}
```

Then apply `id("dev.balakmran.sterling")` without a version.

To try it without editing `settings.gradle.kts`, pass the clone on the command
line. It replaces whatever version the build asks for:

```bash
./gradlew --include-build ../sterling build
```
