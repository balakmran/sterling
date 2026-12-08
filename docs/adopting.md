# Adopting Sterling

## A path for an existing codebase

Each step is one pull request, and `main` stays green throughout:

1. **Apply Sterling on `LENIENT`.** `sterling.profile=lenient` in
   `gradle.properties`. The tools run on demand, but `check` doesn't run the
   gate, and Error Prone's and NullAway's errors are reported as warnings, so
   nothing new fails `build`. Take inventory there with
   `./gradlew stlLint --continue`: every module compiles, and each module's
   [findings file](tools.md#the-findings-file) lists what Error Prone and
   NullAway report.
   On `STANDARD`, a compile error in one module skips every module that
   depends on it, even with `--continue`, so their findings stay hidden until
   it's fixed.
2. **Reformat, or choose not to.** See [below](#reformatting-and-first-findings).
3. **Clear Error Prone's findings.** Fix them, or disable a check by name
   while you work through it.
4. **Switch to `STANDARD`.** Remove the property. SpotBugs and coverage join
   the gate. If coverage is below the thresholds, set `coverage.newCodeFrom` to
   your default branch (`origin/main`) so the thresholds apply to new code only
   (see [New-code coverage](coverage.md#new-code-coverage)); that holds new lines to
   80% without a number tuned to today's codebase. A project that would rather
   measure everything sets `coverage.instruction` and `coverage.branch` to where
   the codebase is today, and raises them as tests are added. If SpotBugs reports
   more than you can fix first, take a
   [baseline](spotbugs.md#spotbugs-baseline) so only new findings fail.
   `stlCheck`, and `check` with it, runs every `Test` task, integration tests
   included, also with coverage off (see [Coverage](coverage.md)). On a large build, try it first where those tests
   can run, such as with Docker for Testcontainers.
5. **Mark packages `@NullMarked`, one at a time.** NullAway checks only
   those (see [Null checking](nullaway.md)), and
   `stlInfo` counts how many of the main packages are marked. The ones left
   are listed under `nullAway.packages.unmarked` in `./gradlew -q stlInfo --json`;
   mark a few per pull request, leaf packages first, and fix what NullAway then
   reports. The `null-mark-packages` skill of the
   [agent plugin](agents.md)
   does that in batches of up to five packages, one commit each. Once every
   main package is marked (`N of N` in `stlInfo`, and `unmarked` empty), set
   `nullAway.requireExplicitNullMarking = true` so a new package can't slip in
   unmarked (see
   [Locking `main`](nullaway.md#locking-main-with-requireexplicitnullmarking)).
6. **Move to `STRICT`** once the codebase is clean, or run it in CI only with
   `-Psterling.profile=strict`.

## Reformatting and first findings

Sterling enforces google-java-format 2.0, which formats some code
differently from 1.x and indents by 2. There are three ways in:

- **Reformat once** (the default). One commit touches every file, and
  `git blame` is told to skip it:

  ```bash
  ./gradlew stlFmt
  git commit -am "style: reformat with google-java-format 2.0"
  git rev-parse HEAD >> .git-blame-ignore-revs
  git config blame.ignoreRevsFile .git-blame-ignore-revs
  ```

- **AOSP style**, for a codebase that already indents by 4. The same
  formatter with 4-space indentation, so the reformat is far smaller:

  ```kotlin
  import dev.balakmran.sterling.FormatSettings

  sterling {
      format { style = FormatSettings.Style.AOSP }
  }
  ```

- **Ratchet**: format only what changes. `stlFmtCheck` and `stlFmt` then
  cover only files that differ from a git reference, so untouched files keep
  their layout until someone edits them:

  ```kotlin
  sterling {
      format { ratchetFrom = "origin/main" }
  }
  ```

  Spotless compares each file with the merge base of `HEAD` and the
  reference, not with the reference's tip, so commits on `main` since the
  branch started don't count. The reference must exist locally. A shallow CI
  checkout fails with Spotless's "No such reference" error, or can't find
  the merge base. Fetch the full history (`fetch-depth: 0` with
  `actions/checkout`), or fetch the branch with its history before the
  build:

  ```bash
  git fetch --unshallow origin main
  ```

AOSP and ratchet combine. Either can be dropped later: run `stlFmt` once
without it, as in the first option.

Error Prone will likely report a first batch of findings. Fix them, turn
individual checks off with `errorProne { disable("CheckName") }` while you
work through them, or
[suppress a single finding](tools.md#suppressing-one-finding).

## Already applying Spotless, SpotBugs or NullAway

A build that sets these tools up itself needs a few lines removed first, or
Sterling fails with a message naming each one. [Migrating to
Sterling](migrating.md) lists them, from Spring's NullAway snippet and from a
hand-written `build-logic`.

## Dependency verification

A build with `gradle/verification-metadata.xml` fails at configuration once
Sterling is added, naming Sterling's jar and the tools' plugins as artifacts
that failed verification. Add them to the file, then review its diff:

```bash
./gradlew --write-verification-metadata pgp,sha256 --export-keys help
```

Gradle resolves every configuration for it, so the tools Sterling adds when
a task needs them, such as Error Prone and SpotBugs, are listed too.
`--export-keys` updates the keyring a build with key servers turned off keeps
next to the file. Run it again after each Sterling upgrade.

## Multi-module builds

Put Sterling in a convention plugin, so every module gets the same version
and settings. In `build-logic`, an included build:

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

To keep the version in the root's version catalog, `build-logic` imports it,
since an included build doesn't see the catalog of the build that includes it:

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

`build-logic/build.gradle.kts` then has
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

Each module applies the convention plugin, and can override any setting for
itself:

```kotlin
// billing/build.gradle.kts
plugins { id("java-conventions") }

sterling { coverage { instruction = 60 } }
```

A module that adopts later than the others sets its own profile in its build
script:

```kotlin
// legacy/build.gradle.kts
import dev.balakmran.sterling.Profile

plugins { id("java-conventions") }

sterling { profile = Profile.LENIENT }
```

`sterling.profile` in a module's own `gradle.properties` has no effect: Gradle
reads that property from the root's `gradle.properties`, `-P` and the Gradle
user home only. A `profile` set in the script also wins over
`-Psterling.profile=strict`, so a CI run on `STRICT` leaves that module
`LENIENT`.

For a SpotBugs [baseline](spotbugs.md#spotbugs-baseline), set
`spotbugs.baselineFile` once in the convention plugin and run
`./gradlew stlSecBaseline` from the root. `file(...)` there resolves in each
module, so each gets its own `config/spotbugs/baseline.xml`: the findings in a
module that has some, an empty one in a module that has none, which
`spotbugsMain` needs while the setting names it, and none in a module without
classes. Commit them all, and run `stlSecBaseline` in a module again when it
gets its first classes.

`./gradlew stlCheck` at the root runs every module's gate, and
`./gradlew stlInfo` prints each module's settings. Coverage is measured and
checked per module. When one module's tests cover another, name it in
[`sterlingTestedBy`](coverage.md#tests-in-another-module). For one combined report,
Gradle's `jacoco-report-aggregation` plugin can write it; Sterling doesn't check it.

## Spring Boot

Apply Sterling next to the Spring Boot plugin; nothing else is needed. Tests
rarely run the application class's `main` method, so Sterling leaves the main
class out of coverage, with the classes compiled from generated sources (see
[Coverage](coverage.md)). Integration test suites count towards
coverage too. For NullAway on Spring code, see
[NullAway with Spring](nullaway.md#nullaway-with-spring).

## Running the gate before you push

To check formatting before every commit and run the whole gate before every
push, with [prek](https://github.com/j178/prek) or pre-commit, add this
`.pre-commit-config.yaml`:

```yaml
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

To have [Claude Code](https://claude.com/claude-code) format and lint whenever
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

Clone Sterling next to your project and include its build from your
project's `settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("../sterling")
}
```

Then apply `id("dev.balakmran.sterling")` without a version.

To try it without editing `settings.gradle.kts`, pass the clone on the
command line instead; it replaces whatever version the build asks for:

```bash
./gradlew --include-build ../sterling build
```
