# Upgrading Sterling

One section per release that changes something you may notice, newest first:
settings renamed or removed, defaults that changed, and tool bumps that can
change findings. Why a minor release can fail a build that changed nothing is
in [What an upgrade can change](tools.md#what-an-upgrade-can-change).

Move one minor release at a time, in its own pull request: bump the version,
run `./gradlew build`, and fix or disable what newly fails.

## 0.9.0 to 0.10.0

**Can add findings:** no.

**New in the agent plugin.** The `fix-cves` skill bumps dependencies with known
vulnerabilities and keeps each bump only if `stlCheck` passes (see [Fixing vulnerable
dependencies](vulnerabilities.md)). Update the plugin to get it; nothing in your build
changes.

**Behaviour changes.**

- **JaCoCo instruments only the classes your build compiles,** so tests run faster:
  about 1.3 seconds on a small Spring Boot service. Sterling's coverage numbers don't
  change. A JaCoCo report of your own that measures a library's classes would find them
  uncovered: set the agent's `includes` yourself (see
  [What the agent instruments](coverage.md#what-the-agent-instruments)).
- **SpotBugs' JVM compiles its code on three threads,** not on up to a dozen, leaving
  CPU time to your tests. If your build sets `spotbugs { jvmArgs = ... }`, nothing
  changes; add `-XX:CICompilerCount=3` to your list to get it too.
- **Error Prone and NullAway stay loaded between compiles,** which saves most in a build
  with several modules. The `errorprone` configuration gets one more file,
  `build/sterling/errorprone-loader.jar`, written by `stlErrorProneLoader`. Findings don't
  change (see [Kept loaded between compiles](error-prone.md#kept-loaded-between-compiles)).

## 0.8.0 to 0.9.0

**Can add findings:** no. A compile that failed on a `-Werror` from an argument
provider now also lists Error Prone's and NullAway's findings.

**Renamed tasks.** Change them in CI scripts, hooks and build scripts:

| 0.8.0 | 0.9.0 |
|---|---|
| `stlSec` | `stlBugs` |
| `stlSecBaseline` | `stlBugsBaseline` |

The tasks do what they did. "Sec" was short for security, and they run SpotBugs'
general bug patterns, not a security scan. The old names still run the new tasks,
print a warning once they pass, and will be removed in 1.0.

> [!IMPORTANT]
> `stlCheck` depends on `stlBugs`, not `stlSec`. A build script that adds to the
> gate with `tasks.named("stlSec") { dependsOn(...) }` must name `stlBugs`, or
> `stlCheck` and `check` no longer run what it adds.

**Behaviour changes.**

- **A `-Werror` your build adds through a `CommandLineArgumentProvider` is handled
  like one in `compilerArgs`:** the compile fails once Error Prone has reported
  everything, not at javac's first warning, and `stlInfo` names the compile task.
- **`stlFix` works in a build that adds `-Werror` itself.** A javac warning such as
  `[removal]` used to stop it before it patched anything. The gate still fails on
  that warning.
- **Java sources are formatted in `compileJava`'s `options.encoding`,** where
  Spotless read them as UTF-8 and failed on, say, ISO-8859-1 sources. An encoding
  you set in `spotless { java { } }` still wins (see
  [Formatting](formatting.md#what-is-formatted-and-what-is-left-alone)).
- **A second Java formatter in `spotless { java { } }` is warned about,** such as
  `palantirJavaFormat()` or `eclipse()`. Both run, as before, and the last one
  added decides the layout (see
  [Two Java formatters in Spotless](troubleshooting.md#two-java-formatters-in-spotless)).
- **`format.enabled = false` leaves `spotless { java { } }` to your build.** Sterling
  still added google-java-format and set the target, so `spotlessApply` and
  `spotlessCheck` ran it, over or under your own formatter. If you turned formatting
  off but run those two tasks for google-java-format, add `googleJavaFormat()` to
  your Spotless block (see
  [Using another formatter](formatting.md#using-another-formatter)).
- **Sterling's own errors end with a link** to their entry in
  [Troubleshooting](troubleshooting.md), in the console and in the findings file. A
  script that matches a whole message needs to allow for it.
- **`stlInfo` and `spotbugs.excludeFilter` read files that aren't UTF-8:** a
  `package-info.java` or `module-info.java` in an encoding such as ISO-8859-1, and
  an exclude filter in the one its XML declaration names. Both failed with a
  `MalformedInputException`.
- **`stlInfo` no longer shows Sterling's own versions as `(project override)`** when
  it runs in the same build as a compile.

## 0.7.0 to 0.8.0

**Can add findings:** no build that passed fails now. A `STRICT` build that failed
on a javac warning now also lists Error Prone's and NullAway's findings.

**Behaviour changes.**

- **`warningsAsErrors` no longer passes `-Werror` to a source set's compile.** With
  it, javac counted a lint warning such as `[removal]` as an error, and Error Prone
  then skipped its analysis, so `STRICT` reported the javac warning alone. Sterling
  now fails the compile once it has finished, with
  `Compilation reported N warning(s), and sterling.errorProne.warningsAsErrors is on.`,
  after every finding is printed and in the findings file. A warning in a source
  an annotation processor generates still fails it; one javac prints without a
  source file, such as an `[options]` one, no longer does. A `JavaCompile` task
  outside the source sets still gets `-Werror`.
- **A `-Werror` your build adds to a source set's compile is handled the same
  way:** Sterling takes it out of javac's arguments for the run and fails the
  compile once Error Prone has reported everything, with `...and its compiler
  arguments have -Werror.` `stlInfo` names those compile tasks.
- **javac's German, Japanese and Simplified Chinese output is read too,** for the
  findings file and `warningsAsErrors`, where 0.7.0 read English only.
- **Every module recompiles once,** since the compile tasks' inputs changed.
- **The findings file has new keys:** `profile` at the top, and `stale` on each
  finding, true for a compile finding whose severity this build's settings could
  change, made by a compile that didn't run since. A diagnostic javac prints more than once is
  written once, and compile errors in annotation processors' output are listed.
  `schemaVersion` stays 1 (see [The findings file](tools.md#the-findings-file)).
- **With `--continue`, `stlFindings` also runs in a module whose compile was
  skipped** because another module failed, so its file says which entries are stale.
  A compile that has never run is named in the new `notCompiled` key, so an empty
  file doesn't read as a clean module.
- **`stlSecBaseline` writes no file in a module without classes,** where
  `spotbugsMain` has nothing to analyse, and says to run it again once the
  module has some. A module with classes and no findings still gets an empty
  baseline, which `spotbugsMain` needs while `spotbugs.baselineFile` names it.
- **A format failure says to run `stlFmt`,** not `spotlessApply`. A
  `runToFixMessage` your build sets on the Spotless check tasks still wins.
- **`./gradlew tasks --group sterling` lists only the tasks you run.**
  `stlSpotbugsFilter` and `stlToolchainCheck` have no group, like the other
  internal tasks; their names don't change.
- **`stlInfo` shows a `coverage.instructionFloor` set without
  `coverage.newCodeFrom`,** as having no effect, where it left the floor out.
- **`stlInfo` flags a Java toolchain below 21,** which `stlToolchainCheck` fails,
  where it printed the version alone.

## 0.6.0 to 0.7.0

**Can add findings:** no.

**Behaviour changes.**

- **Every module recompiles once.** Sterling keeps each compile's findings as one of its
  outputs, which changes the compile tasks' cache key, so the first build on 0.7.0
  compiles every source set again and the build cache holds new entries.
- **javac prints every warning and error** on every profile: Sterling passes
  `-Xmaxwarns 10000 -Xmaxerrs 10000`, where only `LENIENT` raised the warning cap. A
  build that failed with more than 100 errors now prints all of them.
- **`stlFindings` runs after every compile task, `spotbugsMain` and the coverage
  tasks**, and writes `build/sterling/findings.json` with what they found (see
  [The findings file](tools.md#the-findings-file)).
- **`stlFmt` and `stlFmtCheck` no longer run generators.** Sterling sets Spotless's
  Java target to the source directories on every project, where 0.5.0 did only with
  Spring Boot's AOT plugin, so a generator that writes into a source set, such as
  protobuf's `generateProto`, no longer runs to format or check formatting, and
  sources under `build/generate*` are left alone. A `target(...)` in your build
  script still wins; one set before Sterling is applied, as in a convention plugin,
  is replaced (see [Formatting](formatting.md)).
- **`stlInfo`'s text names the project** on a new `Project:` line under the version: its
  path, such as `:api`, or the root project's name. `-q` output from a multi-module build
  then tells the modules apart.
- **`stlInfo --json` has new keys:** `projectDir` and `findings`, in a project that
  applies `java`. `schemaVersion` stays 1.
- **The agent skills need 0.7.0.** `fix-findings` and `null-mark-packages` read the
  findings file; on an older Sterling they stop and point to `upgrade`. `adopt` writes
  a SpotBugs baseline with `stlSecBaseline`.
- **`stlSecBaseline` writes the SpotBugs baseline** that `spotbugs.baselineFile` names
  (see [SpotBugs baseline](spotbugs.md#spotbugs-baseline)). A baseline copied from
  `main.xml` keeps working; run `stlSecBaseline` once to replace it with a file that
  changes only where a finding does.

## 0.5.0 to 0.6.0

**Can add findings:** no, but `stlCheck` can newly fail where it passed without
checking anything.

**Behaviour changes.**

- **A module with code and no tests fails `stlCov`** at 0% coverage. It used to pass,
  though adding one empty test made it fail. Add a test, or set
  `coverage.instruction` and `coverage.branch` to 0. `-x test` still skips the
  whole-project check (see [Code without tests](coverage.md#code-without-tests)).
- **A module tested only from another module fails the same way.** Name the other
  module with `dependencies { sterlingTestedBy(project(":integration-tests")) }` and its
  tests count (see [Tests in another module](coverage.md#tests-in-another-module)).
- **New-code coverage does the same:** with `coverage.newCodeFrom` set, a module with
  code and no tests fails even when no line of `main` changed.
- **`format.ratchetFrom` no longer sets `coverage.newCodeFrom`.** A project that set only
  `ratchetFrom` goes back to thresholds on the whole project, so `stlCov` can newly
  fail. To keep measuring new code, set the same reference:

    ```kotlin title="build.gradle.kts"
    sterling {
        format { ratchetFrom = "origin/main" }
        coverage { newCodeFrom = "origin/main" }
    }
    ```

    If CI passes `-Psterling.coverage.newCodeFrom`, set that property in
    `gradle.properties` instead, because a value in the build script wins over it.
    `newCodeFrom.convention(null)` still works, and you can remove it unless that property
    is set.

- **`stlCheck` runs the tests with coverage off,** as on `LENIENT`, so a failing test
  fails it. It runs every `Test` task, including suites such as `integrationTest`;
  `coverage.testTasks = setOf("test")` narrows them. With the gate wired to
  `check`, `build` then runs those suites too.
- **`stlCov` writes a 0% report** when there is code and no tests, where it wrote none.
- **A disabled test task counts as no tests.** Coverage data left by an earlier run of a
  test task with `enabled = false` no longer counts.
- **`errorProne.disabledChecks` is gone.** `errorProne.checks`, a map from check name
  to severity, replaces it, and `disable(...)` works as before. Replace
  `disabledChecks.add("CheckName")` with `disable("CheckName")`. A script that reads
  the property can read `checks` instead, or `errorProne.disabledChecks` in
  `stlInfo --json`, which stays.
- **`stlInfo --json` has new keys:** `coverage.testedBy`, `coverage.instructionFloor`,
  `errorProne.warnChecks` and `errorProne.errorChecks`. `schemaVersion` stays 1.
- **More generated code is left alone.** Source directories under any `build/generate*`
  directory count as generated, not just `build/generated`: the defaults of OpenAPI
  Generator, jOOQ, Avro and ANTLR. Every tool skips them, which removes findings.
  Coverage can move either way, because those classes leave the total. A workaround
  that moves generated code under `build/generated` still works (see
  [Generated code](error-prone.md#generated-code)).
- **The agent plugin's skills have shorter names:** `adopt`, `fix-findings`, `upgrade`
  and `conventions` replace `adopt-sterling`, `fix-sterling-findings`,
  `upgrade-sterling` and `sterling-conventions`. In Claude Code,
  `/sterling:adopt-sterling` is now `/sterling:adopt`. Asking in plain words works as
  before.

**New, and optional:**

- **`errorProne { warn(...) }` and `error(...)`** set a check's severity, beside
  `disable(...)` (see [Check severities](error-prone.md#check-severities)). Unlike a
  severity set on `options.errorprone`, `error(...)` follows `errorsAsWarnings`, so it
  doesn't fail a `LENIENT` build. To move such a setting into Sterling, replace
  `options.errorprone.error("CheckName")` in `tasks.withType<JavaCompile>()` with
  `errorProne { error("CheckName") }`.
- **`coverage.instructionFloor`** sets a minimum for the whole project's instruction
  coverage while `coverage.newCodeFrom` is set, so deleting tests no longer passes
  (see [A floor for the whole project](coverage.md#a-floor-for-the-whole-project)).

## 0.4.0 to 0.5.0

**Can add findings:** no.

**Behaviour changes.**

- **Spring Boot's AOT source sets are out of `stlLint`, `stlFix`, `stlFmt` and
  `stlFmtCheck`.** With `org.springframework.boot.aot` applied, none of them
  compiles or formats `aot` and `aotTest` any more, so none runs `processAot` or
  `processTestAot`. `compileAotJava` and `nativeCompile` still compile them.
  Sterling now sets Spotless's Java target on these projects, so a
  hand-written `src/aot/java` isn't formatted. A `target(...)` in your build
  script still wins; one set before Sterling is applied, as in a convention
  plugin, is replaced (see [Spring Boot AOT](error-prone.md#spring-boot-aot)).
- **Error Prone's `StringConcatToTextBlock` is off,** because it crashes on
  Lombok's `@NonNull` (see [Lombok](error-prone.md#lombok)). A project that
  overrides Error Prone with a version older than 2.37.0 needs
  `options.errorprone.ignoreUnknownCheckNames = true`.
- **`stlInfo` counts a `@NullUnmarked` package as unmarked.** In a
  `@NullMarked` module, such a package was counted as marked; it's now counted
  apart, as in `5 of 7 main packages @NullMarked, 2 @NullUnmarked`, which is
  what NullAway checks.
- **`stlInfo --json` has three new keys,** `nullAway.requireExplicitNullMarking`,
  `nullAway.packages.nullUnmarked` and `nullAway.packages.unmarked` (the sorted
  names of the packages with neither annotation). `schemaVersion` stays 1.

**New, and optional:**

- `nullAway.requireExplicitNullMarking` fails the build when a class in `main`
  is in a package that is neither `@NullMarked` nor `@NullUnmarked`. It's off in
  every profile; turn it on once every package is marked (see
  [Locking `main`](nullaway.md#locking-main-with-requireexplicitnullmarking) and
  [Adopting](adopting.md#a-path-for-an-existing-codebase)). It replaces a
  hand-written `RequireExplicitNullMarking` severity (see
  [Migrating](migrating.md#from-springs-nullaway-snippet)). In
  0.5.0, Error Prone checks generated code outside `build/generated`, and OpenAPI
  Generator's Gradle plugin writes to `build/generate-resources/main` by default, so
  before you turn the setting on, point its `outputDir` under `build/generated`. From
  0.6.0 there's no need.

## 0.3.0 to 0.4.0

**`format.ratchetFrom` now also sets the coverage base.** A project that sets it gets
[new-code coverage](coverage.md#new-code-coverage): `stlCov` applies `coverage.instruction`
and `coverage.branch` to the lines changed since the merge base with that reference,
not to the whole project, and names each uncovered line. Where the reference is
missing, or a shallow clone doesn't reach the merge base, `stlCov` fails where it
passed (in GitHub Actions, check out with `fetch-depth: 0`). To keep whole-project
coverage, remove the default in the upgrade commit:

```kotlin title="build.gradle.kts"
sterling {
    coverage { newCodeFrom.convention(null) } // the same in Groovy
}
```

`newCodeFrom = null` isn't enough: Gradle falls back to `format.ratchetFrom`.

**Can add findings.** Run the build before merging the upgrade.

- **`stlLint` compiles every source set,** not only `main` and `test`, so Error
  Prone and NullAway findings in an `integrationTest` suite or in test fixtures
  now fail `stlLint`. `build` already compiled them with the same checks, so
  this only moves where the failure first shows.

**New, and optional:**

- `coverage.newCodeFrom` holds new code to the thresholds without tuning them to
  the codebase as it is (see [New-code coverage](coverage.md#new-code-coverage)).
- Sterling warns when it finds the Kotlin JVM plugin or an Android plugin, and
  `stlInfo` lists it under `Not supported` (`unsupportedPlugins` in the JSON).
- Sterling works in a multi-module build with Isolated Projects on (Gradle 9.7 and
  later, where Gradle calls the feature incubating). Two cross-project reads,
  which Isolated Projects forbids, are gone; no setting changes.
- The Windows build and the OpenSSF Scorecard run in Sterling's own CI.

**In 0.4.1,** nothing to change in the build:

- Coverage shortfalls in the Problems report end with the project's name,
  such as `in project ':api'`. Console lines are unchanged.
- With `coverage.instruction` and `coverage.branch` both 0, `stlCovNewCode`
  passes when there is no coverage report, instead of failing.

## 0.2.0 to 0.3.0

**Run `stlFmt` once.** `format.formatAnnotations` is off, so Sterling formats
as google-java-format does, and files where 0.2.0 joined annotations onto one
line (and past the 100-column limit) fail `stlFmtCheck` until reformatted,
though google-java-format is still 2.0.0. Commit the result alone, and add it
to `.git-blame-ignore-revs`. To keep the old layout, set
`format.formatAnnotations = true`. A project's own `formatAnnotations()` in
its `spotless { java { } }` block no longer clashes with Sterling's while that
setting is off.

**Can add findings.** Run the build before merging the upgrade.

- **Error Prone 2.53.0.** `EqualsHashCode` now flags a class that overrides
  `hashCode` without `equals`; `ImpossibleNullComparison` flags impossible null
  comparisons through `Objects.equals`, `Objects.isNull` and `Objects.nonNull`;
  `MustBeClosedChecker` enforces `@MustBeClosed` on method and constructor
  references.
- **NullAway 0.14.4.** Mostly bug fixes, but some report new errors in code that
  passed before: unboxing of a nullable `Iterable`'s elements in an enhanced
  `for` loop, lambda returns checked against unannotated interface methods, and
  the implicit receiver of a call inside an anonymous class.

**`LENIENT` no longer fails compilation** on Error Prone's or NullAway's errors:
they print as warnings (`errorProne.errorsAsWarnings`), and javac prints up to
10,000 of them instead of 100. `STANDARD` and `STRICT` still fail on them. Setting
`errorsAsWarnings` together with `warningsAsErrors` fails the build.

**Console lines changed.** Coverage lines name the source file, such as
`src/main/java/com/example/Foo.java [JaCoCo:INSTRUCTION] 12 of 40 missed`,
where 0.2.0 printed `com/example/Foo.java`. In a multi-module build, SpotBugs
lines are relative to the root project, not the module. A script that parses
these lines should read the new shape; `stlInfo --json` reports it as
`consoleFormat` 1 (see [Reading Sterling's output](tools.md#reading-sterlings-output)).

**Other tool versions:** Spotless 8.12.0, the SpotBugs Gradle plugin 6.5.15 and
Gradle 9.9.2 for Sterling's own build; google-java-format, JSpecify, SpotBugs and
JaCoCo are unchanged.

**New, and optional:**

- [`stlFix`](error-prone.md#fixing-with-stlfix) applies Error Prone's fixes, such as
  moving `@Nullable` after the modifiers, then formats; `errorProne.patchChecks`
  chooses the checks.
- `spotbugs.baselineFile` takes a [baseline](spotbugs.md#spotbugs-baseline), so only
  new SpotBugs findings fail.
- NullAway's JSpecify annotations are now on every source set's compile classpath,
  not only `main` and `test`.
- `stlInfo` shows how many main packages are `@NullMarked`.
- SpotBugs findings and coverage shortfalls also appear in Gradle's problems
  report, and [a GitHub Actions problem matcher](tools.md#reading-sterlings-output) annotates pull requests.
- New pages: [Sterling in plain Gradle](plain-gradle.md) and
  [Compatibility](compatibility.md).

## 0.1.0 to 0.2.0

**Can add findings.** Run the build before merging the upgrade.

**New NullAway options.** Sterling now sets `NullAway:CheckContracts` and
`NullAway:HandleTestAssertionLibraries` on every compilation. `CheckContracts`
reports a method whose body breaks its `@Contract` when the contract ends in
`!null`, such as `!null -> !null`, in `@NullMarked` code. The other option
makes AssertJ's and JUnit's assertions count as null checks, so it removes
findings in tests. Remove your own copies of either option, and of
`NullAway:CustomContractAnnotations`, which NullAway doesn't need for any
annotation named `Contract`. To keep one off, set it on the compilation
(see [NullAway with Spring](nullaway.md#nullaway-with-spring)).

**Coverage numbers change.** `stlCov` now counts every `Test` task, such as an
`integrationTest` suite, and leaves out classes compiled from generated
sources and, with the `org.springframework.boot` plugin, the application's
main class. Measured coverage usually rises, so thresholds you set to the old
number may now be loose: re-measure with `./gradlew stlCov` and raise them. If
you listed the integration tests' tasks or generated packages yourself, they
are now redundant. To go back to counting only `test`, set
`coverage.testTasks = setOf("test")`.

**The `Application*` exclude can go.** 0.1.0's README suggested
`coverage.excludes.add("com/example/Application*")` for a Spring Boot service.
Sterling now leaves the main class out itself; remove the exclude, and any
other that only covered generated code.

**google-java-format is unchanged** (2.0.0), so `stlFmtCheck` gives the same
answer as before and no reformat is needed.

**Other tool versions** are the same as 0.1.0: Error Prone 2.52.0, NullAway
0.14.3, JSpecify 1.0.1, SpotBugs 4.10.5, JaCoCo 0.8.16.

**New, and optional:**

- `format.style = AOSP` formats with 4-space indentation, and
  `format.ratchetFrom` formats only files that differ from a git reference
  (see [Adopting](adopting.md#reformatting-and-first-findings)).
- `coverage.testTasks` narrows which `Test` tasks count.
- Tool versions can be overridden, supported and shown by `stlInfo` as
  "project override" (see [the tools](tools.md#using-a-different-tool-version)).
- `stlSec` and `stlCov` print their findings and shortfall to the console when
  they fail.
- `./gradlew -q stlInfo --json` prints the configuration as JSON
  (see [Configuring Sterling](configuration.md#reading-the-configuration-as-json)).
