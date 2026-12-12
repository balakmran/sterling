# Troubleshooting

<!-- Sterling's errors link to these headings' anchors (internal/Troubleshooting.java), and
released jars keep printing them. Never rename a heading that has shipped: to reword one, keep
its old anchor working with a hash redirect in overrides/main.html, as tools/ has. -->

Each of Sterling's own errors names the setting or task at fault and what to do.
This page lists them by their exact text, with why they happen, followed by
failures that come from other plugins once Sterling is added. Each of Sterling's
errors listed here ends with a link to its entry, which the quotes leave out. Search for the line
Gradle printed.

Findings themselves, such as an Error Prone check or a SpotBugs pattern, aren't
errors in this sense: [Versions and reports](tools.md#reading-sterlings-output)
says how to read them, and [Suppressing one finding](tools.md#suppressing-one-finding)
how to silence one.

## When the build starts

### The Gradle daemon runs on a JDK below 21

```text
Sterling requires Gradle to run on JDK 21+ (found 17). Run ./gradlew updateDaemonJvm --jvm-version=21, or point JAVA_HOME at JDK 21+.
```

google-java-format runs inside the Gradle daemon, so the daemon needs JDK 21 or
later, whatever the project compiles for. `updateDaemonJvm` writes
`gradle/gradle-daemon-jvm.properties`; commit it, so every machine and CI run use
the same JDK.

### The toolchain is below Java 21

```text
Sterling requires a Java 21+ toolchain (found 17). Set java.toolchain.languageVersion to 21 or later.
```

Error Prone runs inside javac, so the toolchain that compiles the project needs
Java 21 or later. `stlToolchainCheck` fails before `compileJava` starts. To keep
shipping older bytecode, compile with 21 and set the release:

```kotlin title="build.gradle.kts"
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

tasks.withType<JavaCompile>().configureEach { options.release = 17 }
```

When a convention plugin sets the toolchain to 17, set it again in the build
script as above: the build script runs after the plugin, so its value wins.

### The full SpotBugs plugin is applied

```text
Sterling applies SpotBugs itself, with com.github.spotbugs-base, and registers spotbugsMain. Remove the com.github.spotbugs plugin; spotbugs { } settings keep working.
```

The full plugin attaches SpotBugs to `check`, where only `stlCheck` belongs.
[What to remove](migrating.md#what-to-remove) lists the other lines a build
no longer needs.

### Spotless already runs google-java-format

```text
Sterling adds google-java-format 2.0.0 to Spotless itself. Remove googleJavaFormat() from the project's spotless { java { } } block; its other steps keep working.
```

Sterling configures the formatter, so a second `googleJavaFormat()` step in the
project's own `spotless { java { } }`, often from a convention plugin, is a
duplicate. With `format.formatAnnotations = true` the message names
`formatAnnotations()` too.

### Two Java formatters in Spotless

```text
Spotless runs palantirJavaFormat() after Sterling's google-java-format in project ':api', so stlFmt and stlFmtCheck follow palantirJavaFormat(). Remove palantirJavaFormat() from the project's spotless { java { } } block.
```

A warning: the build goes on, but not in the layout you may expect. Spotless runs
every formatter in the project's `spotless { java { } }` in the order they were
added, and the last one decides. A `palantirJavaFormat()`, `eclipse()` or
`princeOfSpace()` in the build script comes after Sterling's, so the code isn't
in google-java-format's layout, though `stlFmtCheck` passes.

In a convention plugin applied before Sterling, the other formatter runs first and
does nothing that lasts:

```text
Spotless runs palantirJavaFormat() before Sterling's google-java-format in project ':api', which overwrites it. Remove palantirJavaFormat() from the project's spotless { java { } } block.
```

Either way, remove the other formatter. After removing one that ran last, run
`stlFmt` once. To keep it instead,
[turn Sterling's formatting off](formatting.md#using-another-formatter). The warning appears when Gradle configures the build, so a reused
configuration cache doesn't repeat it.

### Dependency verification fails

```text
Dependency verification failed for configuration 'classpath'
```

A build with `gradle/verification-metadata.xml` fails at configuration until
Sterling's jar and the tools' plugins are added to it.
[Dependency verification](adopting.md#dependency-verification) gives the command.

### Spotless can't set the property taskService

```text
Cannot set the value of task ':orders:spotlessJava' property 'taskService' of type com.diffplug.gradle.spotless.SpotlessTaskService loaded with ... using a provider of type com.diffplug.gradle.spotless.SpotlessTaskService loaded with ...
```

In a multi-module build, Gradle loads a module's plugins separately when its
`plugins { }` block differs from the other modules', as when only one applies Spring
Boot. Spotless, which Sterling applies, shares one service between modules and fails
when two copies of it are loaded. Load the plugin that brings Sterling once, in the
root's `build.gradle.kts`:

```kotlin title="build.gradle.kts"
plugins { id("java-conventions") apply false }
```

That is the convention plugin of [Multi-module
builds](adopting.md#multi-module-builds). Without one, it's
`id("dev.balakmran.sterling") version "<version>" apply false`, and the modules apply
Sterling without a version.

## Settings

### An unknown profile

```text
Unknown sterling.profile 'relaxed'. Allowed values: lenient, standard, strict.
```

The [`sterling.profile`](configuration.md#profile) property, from
`gradle.properties` or `-P`, takes one of the three
[profiles](configuration.md#profile-defaults), in any case.

### A percentage outside 0 to 100

```text
sterling.coverage.instruction must be between 0 and 100 (was 800).
```

[`coverage.instruction`](configuration.md#coverageinstruction),
[`coverage.branch`](configuration.md#coveragebranch) and
[`coverage.instructionFloor`](configuration.md#coverageinstructionfloor) are
percentages.

### An empty git reference

```text
sterling.coverage.newCodeFrom must not be empty. Leave it unset to turn it off.
```

[`coverage.newCodeFrom`](configuration.md#coveragenewcodefrom) and
[`format.ratchetFrom`](configuration.md#formatratchetfrom) take a git reference,
or nothing.
An empty one usually comes from a CI variable that's empty on some builds, as in
`-Psterling.coverage.newCodeFrom=$BASE_REF` on a push rather than a pull request.
Pass the property only when the variable is set.

### Errors as warnings and warnings as errors at once

```text
sterling.errorProne.errorsAsWarnings and sterling.errorProne.warningsAsErrors are both true: warnings as errors would turn the demoted errors back into failures. Turn one off; the LENIENT profile sets errorsAsWarnings, and STRICT sets warningsAsErrors.
```

Usually one comes from the profile and the other from the `sterling { }` block.
Set the profile that matches instead, or turn the other setting off:
[`errorsAsWarnings`](configuration.md#errorproneerrorsaswarnings) or
[`warningsAsErrors`](configuration.md#errorpronewarningsaserrors).

### A test task that isn't a Test task

```text
sterling.coverage.testTasks names integTest, which isn't a Test task. The Test tasks are: integrationTest, test.
```

[`coverage.testTasks`](configuration.md#coveragetesttasks) names the project's
own `Test` tasks. A suite in another
module is named with `sterlingTestedBy` instead (see [Another module has no coverage
data](#another-module-has-no-coverage-data)).

## Compiling

### Warnings fail the compile

```text
Compilation reported 1 warning, and sterling.errorProne.warningsAsErrors is on. They are listed above and in build/sterling/findings.json.
```

`STRICT` sets `warningsAsErrors`, so every Error Prone, NullAway and javac lint
warning fails the compile. The message ends `and its compiler arguments have
-Werror.` instead when the build adds `-Werror` itself, often in a convention
plugin. Fix the warnings, or `disable(...)` the check by name
([Check severities](error-prone.md#check-severities)).

### Error Prone crashes with NoClassDefFoundError

```text
error: An unhandled exception was thrown by the Error Prone static analysis plugin.
java.lang.NoClassDefFoundError: com/google/common/util/concurrent/internal/InternalFutureFailureAccess
```

Error Prone needs Guava's `failureaccess` artifact, and the build removed it, for
example through a dependency rule that patches Guava's metadata. Put it back for
Error Prone only:

```kotlin title="build.gradle.kts"
dependencies {
    errorprone("com.google.guava:failureaccess:1.0.3")
}
```

## stlFix

### stlFix in the same build as the gate

```text
:stlFix changes sources, so it can't run in the same build as :stlLint, which verify them. Run :stlFix first, then the verification.
```

Here the build ran `./gradlew stlFix stlLint`; `stlCheck`, `build` or any other
verification is listed the same way. A task either changes sources or verifies
them, never both in one build, so a check never reads half-patched code. Run
`./gradlew stlFix`, then the verification.

## SpotBugs

### An exclude filter that is ignored

```text
stlBugs ignores spotbugs { excludeFilter } in project ':api', because Sterling gives SpotBugs a filter of its own. Move the setting to sterling { spotbugs { excludeFilter } }, which adds to Sterling's filter.
```

A warning: the build goes on, and the findings your filter excludes are reported.
`stlBugsBaseline` gives it too, and writes those findings to the baseline.
`spotbugsMain` reads the filter Sterling merges from its own exclusions and
[`spotbugs.excludeFilter`](configuration.md#spotbugsexcludefilter) in the
`sterling` block. The file itself needs no change.

SpotBugs' own setting still works for a SpotBugs task you register yourself, such
as `spotbugsTest`. Set both to keep it for that task; the warning then stops. It
appears when Gradle configures the build, so a reused configuration cache doesn't
repeat it.

### stlBugsBaseline without a baseline file

```text
stlBugsBaseline writes the baseline spotbugsMain reads, and none is set. Set sterling { spotbugs { baselineFile = file("config/spotbugs/baseline.xml") } }, then run it again.
```

The baseline has no default path: set it, then run `stlBugsBaseline`
([SpotBugs baseline](spotbugs.md#spotbugs-baseline)).

## Coverage

### No test ran with coverage

```text
No test ran with coverage. Add a test or, if another module tests this one, name it with dependencies { sterlingTestedBy(project(":...")) }. To stop checking coverage here, set sterling { coverage { enabled = false } }.
```

With `coverage.newCodeFrom` set, the same cause reads:

```text
There is no coverage report, so the lines changed since origin/main can't be measured: no test ran with coverage. Run the tests, or check that coverage.enabled and coverage.testTasks match the tests that run.
```

The module has code, a threshold above 0 and no test that ran. A module tested
from another one names it ([Tests in another module](coverage.md#tests-in-another-module)),
and one with nothing to test, such as a BOM or a module of constants, turns
coverage off.

### Another module has no coverage data

```text
sterlingTestedBy names :integration-tests, which has no coverage data to share. Apply the java and dev.balakmran.sterling plugins there.
```

The testing module measures coverage through Sterling, so it needs both
plugins too.

### newCodeFrom names a reference git can't find

```text
sterling.coverage.newCodeFrom is origin/main, which git can't find. Fetch it, or set the setting to a reference that exists. To measure the whole project instead, leave it unset.
```

CI checkouts usually fetch only the commit being built. Fetch the base branch
before the build (`git fetch origin main`), or check out with `fetch-depth: 0`
in GitHub Actions.

### newCodeFrom in a shallow clone

```text
sterling.coverage.newCodeFrom is origin/main. This is a shallow clone, which has no history back to where it left origin/main. Fetch the full history (in GitHub Actions, `fetch-depth: 0` on checkout). To measure the whole project instead, leave it unset.
```

New-code coverage compares with the merge base, so the clone needs history back
to it. Without a shallow clone the message says the branch and the reference
have no common history: they came from unrelated repositories.

### newCodeFrom outside a git work tree

```text
sterling.coverage.newCodeFrom needs a git work tree, and /work/build-dir isn't in one. To measure the whole project instead, leave it unset.
```

The build runs from a copy without `.git`, such as a source archive or a Docker
build context that leaves it out. Leave `newCodeFrom` unset there, or pass it
only in builds that run from a clone.
