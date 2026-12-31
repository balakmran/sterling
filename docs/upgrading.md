# Upgrading Sterling

This page covers every release that changes something you may notice, newest
first. That includes renamed or removed settings, changed defaults, and tool
upgrades that can change findings. [What an upgrade can
change](tools.md#what-an-upgrade-can-change) explains why a minor release can
fail a build with no code changes.

Upgrade one minor release at a time, each in a separate pull request. Bump the
version, run `./gradlew build`, and fix or disable what newly fails.

## 0.13.0 to 0.14.0

**Can add findings:** no, unless you set `coverage.newCodeFrom`. `stlCov` can
then newly fail, because it counts new code that it used to miss: in git
submodules, in sources that git takes for binary, when the reference is
`@{upstream}`, and when `stlFmt` runs in the same build.

**New: gate only new code.** `errorProne.newCodeFrom` and `spotbugs.newCodeFrom`
make `stlLint` and `stlBugs` fail only on findings on code changed since a git
reference, as `coverage.newCodeFrom` does for coverage. The
`sterling.newCodeFrom` Gradle property sets all three. Nothing changes until you
set one. See [Gate only new code](adopting.md#gate-only-new-code).

**The findings file has two new keys.** `newCode` says whether a finding is on
changed code, and `helpUri` links to the page that explains its rule. Each
tool's `newCodeFrom` is also in `stlInfo --json`. The schema versions stay at 1.

**`stlFmt stlCov` in one build no longer misses uncovered lines** with
`coverage.newCodeFrom` set. Formatting could move the changed lines before
`stlCovNewCode` compared them, so it now runs after.

**`coverage.newCodeFrom` counts changes inside git submodules.** They were left
out, so untested code there passed. If the submodule's clone doesn't have the
commit it was at in the merge base, all of its code counts as new.

**`coverage.newCodeFrom = "@{upstream}"` compares with the branch's upstream.**
On a branch without one, or one that tracks a local branch, the branch was
compared with itself, so nothing counted as new and `stlCov` passed. Without an
upstream it now fails, as it does for any reference git can't find.

**SpotBugs runs faster in multi-module builds.** Sterling now reuses up to 4
SpotBugs processes across modules instead of starting one for each. You don't
have to configure anything, and findings don't change. SpotBugs still starts a
process per module if you add SpotBugs plugins or `extraArgs`, or set its heap
with a flag other than `-Xmx` (see [SpotBugs](spotbugs.md)).

**Moving many files no longer makes old lines new** with `coverage.newCodeFrom`
set. When a branch renames and edits files, only the edited lines count, now for
up to 1,000 files instead of 400. Above that, every line of those files counts,
unless you raise git's `diff.renameLimit`. Finding the changed lines is also
faster, because Sterling no longer reads files that git's index shows are
unchanged, and reads each moved file once. Moving about 400 files could take
minutes.

**Sources that git takes for binary are no longer skipped** with
`coverage.newCodeFrom` set. A NUL character, or a carriage return with no line
feed after it, was enough for none of a file's lines to count as new. `\r\r\n`
line endings, which some conversions leave behind, are one example.

**Compile findings that quote a Unicode line separator are no longer missed.** A
message with a character such as U+2028, from a string in your code, was left out
of the findings file, and `errorProne.newCodeFrom` let it pass.

**Copy the problem matcher again** if you use `errorProne.newCodeFrom` and have
[`sterling-problem-matcher.json`](sterling-problem-matcher.json) in your
repository. The old one doesn't match javac rules with a hyphen, such as
`[javac:this-escape]`.

**Changes in the agent plugin.** Update the plugin to get these:

- **`adopt` can gate only new code** instead of baselining or fixing old findings
  first, if you choose it.
- **`fix-findings` fixes the findings on new code** and leaves the old ones,
  unless you ask for them. It doesn't run `stlFix` while a `newCodeFrom` is set,
  because that would turn old lines into new ones.
- **`conventions` and `fix-findings` say what makes a test worth having.** Each
  test must fail when the code it covers is wrong, and mocks stand in only for
  what a test can't run.
- **`null-mark-packages` works with `errorProne.newCodeFrom` set.** It clears what
  marking a package adds, even though the gate would pass without that.
- **`fix-cves` names every affected module** in its plan and report, such as
  `io.netty:netty-codec-http`, and the files that use it but no test runs.

## 0.12.0 to 0.13.0

**Can add findings.** Run the build before merging the upgrade.

**Error Prone 2.54.0.** These checks report more than before. The first group
fails compilation on `STANDARD` and `STRICT`, the second only on `STRICT`.

Errors:

- `BadShiftAmount` flags an out-of-range shift by a constant, such as
  `x << BITS` with `BITS = 40`. It only saw literals before.
- `SuppressWarningsDeprecated` flags `"deprecated"` given through a constant.
- `LoopConditionChecker` flags a loop whose condition is in extra parentheses,
  such as `while ((i < 3))`, when nothing in the loop changes `i`.
- `CompareToZero` flags Truth assertions on `compareTo`, such as
  `assertThat(a.compareTo(b)).isEqualTo(1)`.
- `UnnecessaryCheckNotNull` flags a null check on a newly constructed string.

Warnings:

- `IfChainToSwitch` flags an `if` chain of three branches; it took four before.
- `MixedMutabilityReturnType` flags more methods that return an immutable
  collection on one path and a mutable one on another. It now knows `List.of`,
  `Set.of`, `Map.of`, `Stream.toList`, `HashSet`, and more collection types.

To keep the old `IfChainToSwitch` limit, pass
`-XepOpt:IfChainToSwitch:MinChainLength=4` to Error Prone. To turn a check off,
use [`errorProne.disable`](configuration.md#errorpronedisable).

**Error Prone's severity flags now apply in order.** This affects you only if
you add flags to `options.errorprone.errorproneArgs` yourself. On `LENIENT`,
`-XepDisableAllWarnings` there now also turns off the errors that Sterling
reports as warnings. Set `options.errorprone.disableAllWarnings = true` instead,
which keeps them.

**`BootclasspathShadowing` can't be disabled.** Error Prone now fails if you
turn it off, so remove it from `errorProne.disable`.

**Fixes.** Both can move your coverage percentage, because they leave generated
classes out of it.

- **Generated classes with `$` in their name are left out,** such as AutoValue's
  `$AutoValue_Order`. SpotBugs reported them, and their code counted towards
  coverage.
- **Generated code is recognized in a moved build directory.** With
  `layout.buildDirectory` set to somewhere not named `build`, or to a directory
  outside the module such as `<root>/build/<module>`, the tools could report
  generated sources, and Spotless could fail because they were outside the
  project.

**Changes in the agent plugin.** Update the plugin to get these:

- **`adopt` and `fix-cves` always wait for you to confirm the plan,** unless the
  request says the plan is already approved. Asking to adopt Sterling or fix
  CVEs doesn't count as approval. A non-interactive run now shows the plan and
  stops without changing anything, so approve the plan in the prompt if you
  automate either skill.
- **`adopt` and `upgrade` no longer rely on the agent's memory for the reformat
  commit.** Git writes the SHA in `.git-blame-ignore-revs`, and the
  google-java-format version in the commit message comes from `stlInfo`. Agents
  sometimes got them wrong.
- **`fix-cves` works in a build with [dependency
  verification](https://docs.gradle.org/current/userguide/dependency_verification.html).**
  Its scan failed when it looked up a release that
  `gradle/verification-metadata.xml` doesn't list yet. Those lookups now skip
  verification; your own dependencies and build plugins are still verified.

## 0.11.0 to 0.12.0

**Can add findings:** no.

**JSON Schemas.** `stlInfo --json` and the [findings
file](tools.md#the-findings-file) now have published JSON Schemas,
[`stl-info.v1.schema.json`](schemas/stl-info.v1.schema.json) and
[`findings.v1.schema.json`](schemas/findings.v1.schema.json). Their content
doesn't change; a script can now validate what it reads.

**Fixes.**

- **A SpotBugs line always starts with a path and ends with a message,** as
  console format 1 says. A finding without a source line printed its bug
  pattern where the path goes; it now names its class. A finding without a
  message printed nothing after the rule; it now repeats the bug pattern. The
  findings file's `message` gets the same fallback.
- **A compile's findings can't fail to clear on Windows.** In a parallel
  build, a compile finishing could try to delete its diagnostics while another
  compile's output was being written there, which Windows refuses.
- **`stlBugsBaselineScan` is no longer listed under Verification tasks.** It's
  an internal step of `stlBugsBaseline`, now in no group like Sterling's other
  helpers.
- **New-code coverage can't overflow.** The percentage was computed as
  `covered * 100` in a `long`; it is now computed exactly, whatever the
  counts.

**Changes in the agent plugin.** Update the plugin to get these:

- **`Detect.java` always prints valid JSON.** When the build failed with a
  control character in its output, such as an ANSI escape, the `adopt` skill
  got JSON it couldn't read.
- **`fix-cves` matches versions in `Scan.java`,** which compiles itself to
  `build/sterling-agent/scan-classes/` for the scan's init script. `cves.json`
  is unchanged, except that a version with a digit from another script, such
  as `١`, no longer fails the scan: only ASCII digits are numbers.
- **`fix-cves` no longer runs out of memory when OSV's database has changed
  since the last scan.** It held the old and the new copy at once, more than
  Gradle's default 512 MB heap; it now holds one, with only the fields it
  reads.
- **`Outcomes.java` refuses a module name starting with `.` or `-`, and an
  `stl` task name that isn't letters and digits,** such as `:..:test` or
  `:app:stl--init-script`. No skill passes one; Gradle never ran them as
  options, but nothing outside Sterling's tasks gets through now.

## 0.10.0 to 0.11.0

**Can add findings:** no.

**Changes in the agent plugin.** Nothing in your build changes. Update the
plugin to get these:

- **The skills' scripts are Java source files,** run with `java`, so they need
  JDK 17 or later on the `PATH` and nothing else. They work the same in Bash,
  PowerShell and cmd, so an agent on Windows no longer needs Git Bash.
- **`fix-cves` suggests only releases your repositories serve.** A release that
  a repository firewall such as Nexus quarantines is skipped and listed with its
  HTTP status, so the plan never names a version the build can't download.
- **`fix-cves` moves a direct dependency to the newest clean patch** of the
  first clean minor, such as 1.2.9 rather than 1.2.5. It falls back to the first
  clean release if that bump fails the gate.
- **`fix-cves` names the proxy settings** when it can't download OSV's
  database (see [Behind a proxy](vulnerabilities.md#behind-a-proxy)), and lists
  advisory ids your build files or `SECURITY.md` name that OSV doesn't have.

## 0.9.0 to 0.10.0

**Can add findings:** no.

**New in the agent plugin.** The `fix-cves` skill bumps dependencies with known
vulnerabilities and keeps a bump only if `stlCheck` passes (see [Fixing
vulnerable dependencies](vulnerabilities.md)). Update the plugin to get it.
Nothing in your build changes.

**Behavior changes.**

- **JaCoCo instruments only the classes your build compiles,** so tests run
  faster, by about 1.3 seconds on a small Spring Boot service. Sterling's
  coverage numbers don't change. If you have a custom JaCoCo report that
  measures a library's classes, it would show them as uncovered, so set the
  agent's `includes` yourself (see [What the agent
  instruments](coverage.md#what-the-agent-instruments)).
- **SpotBugs' JVM uses three compiler threads** instead of up to a dozen, which
  leaves more CPU time for your tests. If your build sets
  `spotbugs { jvmArgs = ... }`, nothing changes. Add `-XX:CICompilerCount=3` to
  your list to get this too.
- **Error Prone and NullAway stay loaded between compiles,** which saves the
  most time in a build with several modules. The `errorprone` configuration gets
  one more file, `build/sterling/errorprone-loader.jar`, written by
  `stlErrorProneLoader`. Findings don't change (see [Kept loaded between
  compiles](error-prone.md#keeping-error-prone-loaded-between-compiles)).

## 0.8.0 to 0.9.0

**Can add findings:** no. A compile that failed on a `-Werror` from an argument
provider now also lists the Error Prone and NullAway findings.

**Renamed tasks.** Change them in CI scripts, hooks, and build scripts:

| 0.8.0 | 0.9.0 |
|---|---|
| `stlSec` | `stlBugs` |
| `stlSecBaseline` | `stlBugsBaseline` |

The tasks work as before. "Sec" was short for security, but they run SpotBugs'
general bug patterns, not a security scan. The old names still run the new tasks
and print a warning once they pass. They will be removed in a later minor
release, which the upgrade notes will name.

> [!IMPORTANT]
> `stlCheck` depends on `stlBugs`, not `stlSec`. If a build script adds to the
> gate with `tasks.named("stlSec") { dependsOn(...) }`, change it to `stlBugs`.
> Otherwise `stlCheck` and `check` no longer run what it adds.

**Behavior changes.**

- **A `-Werror` your build adds through a `CommandLineArgumentProvider` is
  handled like one in `compilerArgs`.** The compile fails after Error Prone has
  reported everything, not at the first javac warning, and `stlInfo` lists the
  compile task.
- **`stlFix` works in a build that adds `-Werror` itself.** A javac warning such
  as `[removal]` used to stop it before it patched anything. The gate still
  fails on that warning.
- **Java sources are formatted in `compileJava`'s `options.encoding`.** Before,
  Spotless read them as UTF-8 and failed on encodings such as ISO-8859-1. An
  encoding you set in `spotless { java { } }` still overrides it (see
  [Formatting](formatting.md#which-files-are-formatted)).
- **Sterling warns about a second Java formatter in `spotless { java { } }`,**
  such as `palantirJavaFormat()` or `eclipse()`. As before, both run and the
  last one added decides the layout (see [Two Java formatters in
  Spotless](troubleshooting.md#two-java-formatters-in-spotless)).
- **`format.enabled = false` leaves `spotless { java { } }` to your build.**
  Before, Sterling still added google-java-format and set the target, so
  `spotlessApply` and `spotlessCheck` ran it along with your formatter. If you
  turned formatting off but use those two tasks for google-java-format, add
  `googleJavaFormat()` to your Spotless block (see [Using another
  formatter](formatting.md#using-another-formatter)).
- **Sterling's error messages end with a link** to their entry in
  [Troubleshooting](troubleshooting.md), in the console and in the findings
  file. Update any script that matches a whole message.
- **`stlInfo` and `spotbugs.excludeFilter` read files that aren't UTF-8.** This
  covers a `package-info.java` or `module-info.java` in an encoding such as
  ISO-8859-1, and an exclude filter in the encoding its XML declaration gives.
  Both used to fail with a `MalformedInputException`.
- **`stlInfo` no longer marks Sterling's pinned versions as
  `(project override)`** when it runs in the same build as a compile.

## 0.7.0 to 0.8.0

**Can add findings:** no build that passed fails now. A `STRICT` build that
failed on a javac warning now also lists the Error Prone and NullAway findings.

**Behavior changes.**

- **`warningsAsErrors` no longer passes `-Werror` to a source set's compile.**
  With `-Werror`, javac counted a lint warning such as `[removal]` as an error,
  and Error Prone then skipped its analysis, so `STRICT` reported only the javac
  warning. Sterling now fails the compile after it has finished, with
  `Compilation reported N warning(s), and sterling.errorProne.warningsAsErrors is on.`,
  so every finding is printed and in the findings file. A warning in a source
  that an annotation processor generates still fails the compile. A warning that
  javac prints without a source file, such as an `[options]` one, no longer
  does. A `JavaCompile` task outside the source sets still gets `-Werror`.
- **A `-Werror` your build adds to a source set's compile is handled the same
  way.** Sterling removes it from javac's arguments for the run and fails the
  compile after Error Prone has reported everything, with
  `...and its compiler arguments have -Werror.` `stlInfo` lists those compile
  tasks.
- **Sterling reads javac's German, Japanese, and Simplified Chinese output
  too,** for the findings file and `warningsAsErrors`. 0.7.0 read only English.
- **Every module recompiles once,** because the compile tasks' inputs changed.
- **The findings file has new keys.** `profile` is at the top level. Each
  finding has `stale`, which is true for a compile finding whose compile hasn't
  run since, and whose severity this build's settings could change. A diagnostic
  that javac prints more than once is written once, and compile errors in
  annotation processors' output are listed. `schemaVersion` stays 1 (see [The
  findings file](tools.md#the-findings-file)).
- **With `--continue`, `stlFindings` also runs in a module whose compile was
  skipped** because another module failed, so its file shows which entries are
  stale. The new `notCompiled` key lists compiles that have never run, so you
  can tell an empty file from a clean module.
- **`stlSecBaseline` doesn't write a file in a module without classes,** where
  `spotbugsMain` has nothing to analyze. It tells you to run it again once the
  module has some. A module with classes and no findings still gets an empty
  baseline, which `spotbugsMain` needs when `spotbugs.baselineFile` points to
  it.
- **A format failure tells you to run `stlFmt`,** not `spotlessApply`. A
  `runToFixMessage` your build sets on the Spotless check tasks still overrides
  it.
- **`./gradlew tasks --group sterling` lists only the tasks you run.**
  `stlSpotbugsFilter` and `stlToolchainCheck` no longer have a group, like the
  other internal tasks. Their names don't change.
- **`stlInfo` shows that `coverage.instructionFloor` has no effect without
  `coverage.newCodeFrom`.** Before, it didn't show the floor.
- **`stlInfo` flags a Java toolchain below 21,** which makes `stlToolchainCheck`
  fail. Before, it printed only the version.

## 0.6.0 to 0.7.0

**Can add findings:** no.

**Behavior changes.**

- **Every module recompiles once.** Sterling stores each compile's findings as a
  task output, which changes the compile tasks' cache key. The first build on
  0.7.0 compiles every source set again, and the build cache gets new entries.
- **javac prints every warning and error** in every profile. Sterling passes
  `-Xmaxwarns 10000 -Xmaxerrs 10000`, where before only `LENIENT` raised the
  warning limit. A build that failed with more than 100 errors now prints all of
  them.
- **`stlFindings` runs after every compile task, `spotbugsMain`, and the
  coverage tasks,** and writes what they found to `build/sterling/findings.json`
  (see [The findings file](tools.md#the-findings-file)).
- **`stlFmt` and `stlFmtCheck` no longer run generators.** Sterling now points
  Spotless's Java target at the source directories in every project, which 0.5.0
  did only with Spring Boot's AOT plugin. A generator that writes into a source
  set, such as protobuf's `generateProto`, no longer runs to format or check
  formatting, and sources under `build/generate*` aren't formatted. A
  `target(...)` in your build script still overrides Sterling's. One set before
  Sterling is applied, as in a convention plugin, is replaced (see
  [Formatting](formatting.md)).
- **`stlInfo` shows the project** on a new `Project:` line under the version. It
  prints the path, such as `:api`, or the root project's name, so you can tell
  modules apart in `-q` output.
- **`stlInfo --json` has new keys,** `projectDir` and `findings`, in projects
  that apply `java`. `schemaVersion` stays 1.
- **The agent skills need 0.7.0.** `fix-findings` and `null-mark-packages` read
  the findings file. On an older Sterling they stop and point to `upgrade`.
  `adopt` writes a SpotBugs baseline with `stlSecBaseline`.
- **`stlSecBaseline` writes the SpotBugs baseline** to the file set in
  `spotbugs.baselineFile` (see [SpotBugs
  baseline](spotbugs.md#spotbugs-baseline)). A baseline copied from `main.xml`
  still works. Run `stlSecBaseline` once to replace it with a file that changes
  only where a finding does.

## 0.5.0 to 0.6.0

**Can add findings:** no, but `stlCheck` can newly fail where it used to pass
without checking anything.

**Behavior changes.**

- **A module with code and no tests fails `stlCov`** at 0% coverage. It used to
  pass, although adding one empty test made it fail. Add a test, or set
  `coverage.instruction` and `coverage.branch` to 0. `-x test` still skips the
  whole-project check (see [Code without
  tests](coverage.md#code-without-tests)).
- **A module tested only from another module fails the same way.** Add the other
  module with `dependencies { sterlingTestedBy(project(":integration-tests")) }`
  and its tests count (see [Tests in another
  module](coverage.md#tests-in-another-module)).
- **New-code coverage does the same.** With `coverage.newCodeFrom` set, a module
  with code and no tests fails even when no line of `main` changed.
- **`format.ratchetFrom` no longer sets `coverage.newCodeFrom`.** A project that
  set only `ratchetFrom` goes back to thresholds on the whole project, so
  `stlCov` can newly fail. To keep measuring new code, set the same reference:

    ```kotlin title="build.gradle.kts"
    sterling {
        format { ratchetFrom = "origin/main" }
        coverage { newCodeFrom = "origin/main" }
    }
    ```

    If CI passes `-Psterling.coverage.newCodeFrom`, set that property in
    `gradle.properties` instead, because a value in the build script overrides
    it. `newCodeFrom.convention(null)` still works, and you can remove it unless
    that property is set.

- **`stlCheck` runs the tests when coverage is off,** as in `LENIENT`, so a
  failing test fails it. It runs every `Test` task, including suites such as
  `integrationTest`. Use `coverage.testTasks = setOf("test")` to run fewer. If
  the gate is attached to `check`, `build` then runs those suites too.
- **`stlCov` writes a 0% report** when there is code and no tests. Before, it
  didn't write one.
- **A disabled test task counts as having no tests.** Coverage data from an
  earlier run of a test task with `enabled = false` no longer counts.
- **`errorProne.disabledChecks` is gone.** `errorProne.checks`, a map from check
  name to severity, replaces it, and `disable(...)` works as before. Replace
  `disabledChecks.add("CheckName")` with `disable("CheckName")`. A script that
  reads the property can read `checks` instead, or `errorProne.disabledChecks`
  in `stlInfo --json`, which stays.
- **`stlInfo --json` has new keys:** `coverage.testedBy`,
  `coverage.instructionFloor`, `errorProne.warnChecks`, and
  `errorProne.errorChecks`. `schemaVersion` stays 1.
- **Sterling skips more generated code.** Source directories under any
  `build/generate*` directory count as generated, not only `build/generated`.
  These are the defaults of OpenAPI Generator, jOOQ, Avro, and ANTLR. Every tool
  skips them, which removes findings. Coverage can go up or down, because those
  classes no longer count. If you worked around this by moving generated code
  under `build/generated`, that still works (see [Generated
  code](error-prone.md#generated-code)).
- **The agent plugin's skills have shorter names:** `adopt`, `fix-findings`,
  `upgrade`, and `conventions` replace `adopt-sterling`,
  `fix-sterling-findings`, `upgrade-sterling`, and `sterling-conventions`. In
  Claude Code, `/sterling:adopt-sterling` is now `/sterling:adopt`. Asking in
  plain words works as before.

**New and optional:**

- **`errorProne { warn(...) }` and `error(...)`** set a check's severity, like
  `disable(...)` (see [Check severities](error-prone.md#check-severities)).
  Unlike a severity set on `options.errorprone`, `error(...)` follows
  `errorsAsWarnings`, so it doesn't fail a `LENIENT` build. To move such a
  setting into Sterling, replace `options.errorprone.error("CheckName")` in
  `tasks.withType<JavaCompile>()` with `errorProne { error("CheckName") }`.
- **`coverage.instructionFloor`** sets a minimum for the whole project's
  instruction coverage when `coverage.newCodeFrom` is set, so deleting tests no
  longer passes (see [A floor for the whole
  project](coverage.md#a-floor-for-the-whole-project)).

## 0.4.0 to 0.5.0

**Can add findings:** no.

**Behavior changes.**

- **Spring Boot's AOT source sets are out of `stlLint`, `stlFix`, `stlFmt`, and
  `stlFmtCheck`.** With `org.springframework.boot.aot` applied, these tasks no
  longer compile or format `aot` and `aotTest`, so they don't run `processAot`
  or `processTestAot`. `compileAotJava` and `nativeCompile` still compile them.
  Sterling now sets Spotless's Java target in these projects, so a hand-written
  `src/aot/java` isn't formatted. A `target(...)` in your build script still
  overrides Sterling's. One set before Sterling is applied, as in a convention
  plugin, is replaced (see [Spring Boot AOT](error-prone.md#spring-boot-aot)).
- **Error Prone's `StringConcatToTextBlock` is off,** because it crashes on
  Lombok's `@NonNull` (see [Lombok](error-prone.md#lombok)). A project that
  overrides Error Prone with a version older than 2.37.0 needs
  `options.errorprone.ignoreUnknownCheckNames = true`.
- **`stlInfo` counts a `@NullUnmarked` package as unmarked.** In a `@NullMarked`
  module, it used to count such a package as marked. It now counts them
  separately, as in `5 of 7 main packages @NullMarked, 2 @NullUnmarked`, which
  matches what NullAway checks.
- **`stlInfo --json` has three new keys:**
  `nullAway.requireExplicitNullMarking`, `nullAway.packages.nullUnmarked`, and
  `nullAway.packages.unmarked` (the sorted names of the packages with neither
  annotation). `schemaVersion` stays 1.

**New and optional:**

- `nullAway.requireExplicitNullMarking` fails the build if a class in `main` is
  in a package that is neither `@NullMarked` nor `@NullUnmarked`. It's off in
  every profile. Turn it on once every package is marked (see [Locking
  `main`](nullaway.md#locking-main-with-requireexplicitnullmarking) and
  [Adopting](adopting.md#a-path-for-an-existing-codebase)). It replaces a
  hand-written `RequireExplicitNullMarking` severity (see
  [Migrating](migrating.md#from-springs-nullaway-snippet)).

    In 0.5.0, Error Prone checks generated code outside `build/generated`, and
    OpenAPI Generator's Gradle plugin writes to `build/generate-resources/main`
    by default. Before you turn the setting on, point the generator's
    `outputDir` to a directory under `build/generated`. You don't need this from
    0.6.0 on.

## 0.3.0 to 0.4.0

**`format.ratchetFrom` now also sets the coverage base.** A project that sets it
gets [new-code coverage](coverage.md#new-code-coverage). `stlCov` applies
`coverage.instruction` and `coverage.branch` to the lines changed since the
merge base with that reference, instead of to the whole project, and lists each
uncovered line. If the reference is missing, or a shallow clone doesn't reach
the merge base, `stlCov` now fails where it used to pass (in GitHub Actions,
check out with `fetch-depth: 0`). To keep whole-project coverage, remove the
default in the upgrade commit:

```kotlin title="build.gradle.kts"
sterling {
    coverage { newCodeFrom.convention(null) } // the same in Groovy
}
```

`newCodeFrom = null` isn't enough, because Gradle falls back to
`format.ratchetFrom`.

**Can add findings.** Run the build before merging the upgrade.

- **`stlLint` compiles every source set,** not only `main` and `test`, so Error
  Prone and NullAway findings in an `integrationTest` suite or in test fixtures
  now fail `stlLint`. `build` already compiled them with the same checks, so the
  failure only shows up earlier.

**New and optional:**

- `coverage.newCodeFrom` applies the thresholds to new code, so you don't have
  to lower them for the existing codebase (see [New-code
  coverage](coverage.md#new-code-coverage)).
- Sterling warns when it finds the Kotlin JVM plugin or an Android plugin, and
  `stlInfo` lists it under `Not supported` (`unsupportedPlugins` in the JSON).
- Sterling works in a multi-module build with Isolated Projects on (Gradle 9.7
  and later, where Gradle calls the feature incubating). It no longer has the
  two cross-project reads that Isolated Projects forbids, and no setting
  changes.
- The Windows build and the OpenSSF Scorecard run in Sterling's CI.

**In 0.4.1,** you don't have to change anything in the build:

- Coverage shortfalls in the Problems report end with the project's name, such
  as `in project ':api'`. Console lines don't change.
- With `coverage.instruction` and `coverage.branch` both 0, `stlCovNewCode`
  passes when there is no coverage report, instead of failing.

## 0.2.0 to 0.3.0

**Run `stlFmt` once.** `format.formatAnnotations` is off, so Sterling formats
annotations as google-java-format does. 0.2.0 joined some annotations onto one
line, past the 100-column limit, and those files fail `stlFmtCheck` until you
reformat them, even though google-java-format is still 2.0.0. Commit the result
separately and add it to `.git-blame-ignore-revs`.

To keep the old layout, set `format.formatAnnotations = true`. With that setting
off, a `formatAnnotations()` step in your `spotless { java { } }` block no
longer clashes with Sterling's.

**Can add findings.** Run the build before merging the upgrade.

- **Error Prone 2.53.0.** `EqualsHashCode` now flags a class that overrides
  `hashCode` without `equals`. `ImpossibleNullComparison` flags impossible null
  comparisons through `Objects.equals`, `Objects.isNull`, and `Objects.nonNull`.
  `MustBeClosedChecker` enforces `@MustBeClosed` on method and constructor
  references.
- **NullAway 0.14.4.** These are mostly bug fixes, but some report new errors in
  code that passed before. They cover unboxing the elements of a nullable
  `Iterable` in an enhanced `for` loop, lambda returns checked against
  unannotated interface methods, and the implicit receiver of a call inside an
  anonymous class.

**`LENIENT` no longer fails compilation** on Error Prone and NullAway errors.
They print as warnings (`errorProne.errorsAsWarnings`), and javac prints up to
10,000 of them instead of 100. `STANDARD` and `STRICT` still fail on them.
Setting both `errorsAsWarnings` and `warningsAsErrors` fails the build.

**Console lines changed.** Coverage lines show the path of the source file, such
as `src/main/java/com/example/Foo.java [JaCoCo:INSTRUCTION] 12 of 40 missed`.
0.2.0 printed `com/example/Foo.java`. In a multi-module build, SpotBugs lines
are relative to the root project, not the module. Update any script that parses
these lines. `stlInfo --json` reports the new format as `consoleFormat` 1 (see
[Reading Sterling's output](tools.md#reading-sterlings-output)).

**Other tool versions:** Spotless is now 8.12.0, and Sterling's build uses the
SpotBugs Gradle plugin 6.5.15 and Gradle 9.9.2. google-java-format, JSpecify,
SpotBugs, and JaCoCo are unchanged.

**New and optional:**

- [`stlFix`](error-prone.md#fixing-with-stlfix) applies Error Prone's fixes,
  such as moving `@Nullable` after the modifiers, and then formats. Set the
  checks with `errorProne.patchChecks`.
- `spotbugs.baselineFile` sets a [baseline](spotbugs.md#spotbugs-baseline), so
  only new SpotBugs findings fail.
- JSpecify annotations are now on the compile classpath of every source set, not
  only `main` and `test`.
- `stlInfo` shows how many main packages are `@NullMarked`.
- SpotBugs findings and coverage shortfalls also appear in Gradle's problems
  report, and [a GitHub Actions problem
  matcher](tools.md#reading-sterlings-output) annotates pull requests.
- There are two new pages, [Sterling in plain Gradle](plain-gradle.md) and
  [Compatibility](compatibility.md).

## 0.1.0 to 0.2.0

**Can add findings.** Run the build before merging the upgrade.

**New NullAway options.** Sterling now sets `NullAway:CheckContracts` and
`NullAway:HandleTestAssertionLibraries` on every compilation. `CheckContracts`
reports a method in `@NullMarked` code whose body breaks its `@Contract`, when
the contract ends in `!null`, such as `!null -> !null`. The other option makes
AssertJ and JUnit assertions count as null checks, so it removes findings in
tests.

If your build sets either option, remove it. Remove
`NullAway:CustomContractAnnotations` too, which NullAway doesn't need for
annotations named `Contract`. To turn one of the options off, set it on the
compilation (see [NullAway with Spring](nullaway.md#nullaway-with-spring)).

**Coverage numbers change.** `stlCov` now counts every `Test` task, such as an
`integrationTest` suite. It excludes classes compiled from generated sources
and, with the `org.springframework.boot` plugin, the application's main class.
Measured coverage usually goes up, so thresholds you set to the old number may
now be too low. Measure again with `./gradlew stlCov` and raise them. You can
also remove any integration test tasks or generated packages you listed
yourself. To count only `test` again, set `coverage.testTasks = setOf("test")`.

**You can remove the `Application*` exclude.** The README for 0.1.0 suggested
`coverage.excludes.add("com/example/Application*")` for a Spring Boot service.
Sterling now excludes the main class itself, so remove that exclude and any
other that only covered generated code.

**google-java-format is unchanged** (2.0.0), so `stlFmtCheck` gives the same
result as before and you don't need to reformat.

**Other tool versions** are the same as in 0.1.0: Error Prone 2.52.0, NullAway
0.14.3, JSpecify 1.0.1, SpotBugs 4.10.5, and JaCoCo 0.8.16.

**New and optional:**

- `format.style = AOSP` formats with 4-space indentation, and
  `format.ratchetFrom` formats only files that differ from a git reference (see
  [Adopting](adopting.md#reformatting-and-first-findings)).
- `coverage.testTasks` limits which `Test` tasks count.
- You can override tool versions, and `stlInfo` marks them as "project override"
  (see [Versions and reports](tools.md#using-a-different-tool-version)).
- `stlSec` and `stlCov` print their findings and shortfall to the console when
  they fail.
- `./gradlew -q stlInfo --json` prints the configuration as JSON (see
  [Configuration](configuration.md#reading-the-configuration-as-json)).
