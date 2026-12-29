# Troubleshooting

<!-- Sterling's errors link to these headings' anchors (internal/Troubleshooting.java), and
released jars keep printing them. Never rename a heading that has shipped: to reword one, keep
its old anchor working with a hash redirect in overrides/main.html, as tools/ has. -->

Search this page for the line Gradle printed. It lists Sterling's error messages
by their exact text, with the cause and the fix, and some failures that other
plugins cause once you add Sterling. Sterling's messages end with a link to
their entry here, which isn't shown in the quotes.

This page doesn't cover findings, such as an Error Prone check or a SpotBugs
pattern. For those, see [Reading Sterling's
output](tools.md#reading-sterlings-output) and [Suppressing one
finding](tools.md#suppressing-one-finding).

## When the build starts

### The Gradle daemon runs on a JDK below 21

```text
Sterling requires Gradle to run on JDK 21+ (found 17). Run ./gradlew updateDaemonJvm --jvm-version=21, or point JAVA_HOME at JDK 21+.
```

google-java-format runs inside the Gradle daemon, so the daemon needs JDK 21 or
later, whatever Java version the project compiles for. `updateDaemonJvm` writes
`gradle/gradle-daemon-jvm.properties`. Commit that file so every machine and CI
run uses the same JDK.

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

If a convention plugin sets the toolchain to 17, set it again in the build
script as shown above. The build script runs after the plugin, so its value is
used.

### The full SpotBugs plugin is applied

```text
Sterling applies SpotBugs itself, with com.github.spotbugs-base, and registers spotbugsMain. Remove the com.github.spotbugs plugin; spotbugs { } settings keep working.
```

The full plugin attaches SpotBugs to `check`, where only `stlCheck` belongs.
[What to remove](migrating.md#what-to-remove) lists the other lines your build
no longer needs.

### Spotless already runs google-java-format

```text
Sterling adds google-java-format 2.0.0 to Spotless itself. Remove googleJavaFormat() from the project's spotless { java { } } block; its other steps keep working.
```

Sterling already configures the formatter, so a `googleJavaFormat()` step in the
project's `spotless { java { } }` is a duplicate. It often comes from a
convention plugin. With `format.formatAnnotations = true`, the message mentions
`formatAnnotations()` too.

### Two Java formatters in Spotless

```text
Spotless runs palantirJavaFormat() after Sterling's google-java-format in project ':api', so stlFmt and stlFmtCheck follow palantirJavaFormat(). Remove palantirJavaFormat() from the project's spotless { java { } } block.
```

This is a warning, so the build continues, but your code may not get the layout
you expect. Spotless runs the formatters in `spotless { java { } }` in the order
they were added, and the last one decides. A `palantirJavaFormat()`,
`eclipse()`, or `princeOfSpace()` in the build script comes after Sterling's, so
the code doesn't have google-java-format's layout, even though `stlFmtCheck`
passes.

If a convention plugin applied before Sterling adds the other formatter, it runs
first and google-java-format overwrites its changes:

```text
Spotless runs palantirJavaFormat() before Sterling's google-java-format in project ':api', which overwrites it. Remove palantirJavaFormat() from the project's spotless { java { } } block.
```

Either way, remove the other formatter. If it ran last, also run `stlFmt` once.
To keep it instead, [turn Sterling's formatting
off](formatting.md#using-another-formatter). The warning appears when Gradle
configures the build, so you won't see it again when the configuration cache is
reused.

### Dependency verification fails

```text
Dependency verification failed for configuration 'classpath'
```

A build with `gradle/verification-metadata.xml` fails at configuration until you
add Sterling's jar and the tools' plugins to that file. [Dependency
verification](adopting.md#dependency-verification) has the command.

### Spotless can't set the property taskService

```text
Cannot set the value of task ':orders:spotlessJava' property 'taskService' of type com.diffplug.gradle.spotless.SpotlessTaskService loaded with ... using a provider of type com.diffplug.gradle.spotless.SpotlessTaskService loaded with ...
```

In a multi-module build, Gradle loads a module's plugins separately if its
`plugins { }` block differs from the other modules', for example when only one
applies Spring Boot. Spotless, which Sterling applies, shares one service
between modules and fails when two copies of it are loaded. Load the plugin that
applies Sterling once, in the root's `build.gradle.kts`:

```kotlin title="build.gradle.kts"
plugins { id("java-conventions") apply false }
```

This example uses the convention plugin from [Multi-module
builds](adopting.md#multi-module-builds). If you don't have one, use
`id("dev.balakmran.sterling") version "<version>" apply false` in the root, and
apply Sterling without a version in the modules.

## Settings

### An unknown profile

```text
Unknown sterling.profile 'relaxed'. Allowed values: lenient, standard, strict.
```

Set the [`sterling.profile`](configuration.md#profile) property, in
`gradle.properties` or with `-P`, to one of the three
[profiles](configuration.md#profile-defaults), in upper or lower case.

### A percentage outside 0 to 100

```text
sterling.coverage.instruction must be between 0 and 100 (was 800).
```

[`coverage.instruction`](configuration.md#coverageinstruction),
[`coverage.branch`](configuration.md#coveragebranch), and
[`coverage.instructionFloor`](configuration.md#coverageinstructionfloor) are
percentages.

### An empty git reference

```text
sterling.coverage.newCodeFrom must not be empty. Leave it unset to turn it off.
```

The `newCodeFrom` settings and
[`format.ratchetFrom`](configuration.md#formatratchetfrom) take a git reference
or stay unset. The message names the setting, or the `sterling.newCodeFrom`
property if the empty value came from there. It usually comes from a CI variable
that isn't set on every build, such as `-Psterling.newCodeFrom=$BASE_REF` on a push
instead of a pull request. Pass the property only when the variable is set.

### Errors as warnings and warnings as errors at once

```text
sterling.errorProne.errorsAsWarnings and sterling.errorProne.warningsAsErrors are both true: warnings as errors would turn the demoted errors back into failures. Turn one off; the LENIENT profile sets errorsAsWarnings, and STRICT sets warningsAsErrors.
```

Usually one comes from the profile and the other from the `sterling { }` block.
Switch to the profile that matches, or turn off one of the settings:
[`errorsAsWarnings`](configuration.md#errorproneerrorsaswarnings) or
[`warningsAsErrors`](configuration.md#errorpronewarningsaserrors).

### A test task that isn't a Test task

```text
sterling.coverage.testTasks names integTest, which isn't a Test task. The Test tasks are: integrationTest, test.
```

[`coverage.testTasks`](configuration.md#coveragetesttasks) can only list `Test`
tasks in the same project. For a suite in another module, use `sterlingTestedBy`
(see [Another module has no coverage
data](#another-module-has-no-coverage-data)).

## Compiling

### Warnings fail the compile

```text
Compilation reported 1 warning, and sterling.errorProne.warningsAsErrors is on. They are listed above and in build/sterling/findings.json.
```

`STRICT` sets `warningsAsErrors`, so every Error Prone, NullAway, and javac lint
warning fails the compile. If the build adds `-Werror` itself, often in a
convention plugin, the message ends with
`and its compiler arguments have -Werror.` instead. Fix the warnings, or turn
off the check with `disable(...)` (see [Check
severities](error-prone.md#check-severities)).

### Error Prone crashes with NoClassDefFoundError

```text
error: An unhandled exception was thrown by the Error Prone static analysis plugin.
java.lang.NoClassDefFoundError: com/google/common/util/concurrent/internal/InternalFutureFailureAccess
```

Error Prone needs Guava's `failureaccess` artifact, and something in the build
removed it, for example a dependency rule that patches Guava's metadata. Put it
back for Error Prone only:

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

You get this from `./gradlew stlFix stlLint`, and the same happens with
`stlCheck`, `build`, or any other verification task. A build can either change
sources or verify them, so that a check never reads half-patched code. Run
`./gradlew stlFix` first, then the verification in a separate build.

## SpotBugs

### An exclude filter that is ignored

```text
stlBugs ignores spotbugs { excludeFilter } in project ':api', because Sterling gives SpotBugs a filter of its own. Move the setting to sterling { spotbugs { excludeFilter } }, which adds to Sterling's filter.
```

This is a warning, so the build continues, but it reports the findings your
filter excludes. `stlBugsBaseline` prints the same warning and writes those
findings to the baseline. `spotbugsMain` uses a filter that Sterling merges from
its exclusions and
[`spotbugs.excludeFilter`](configuration.md#spotbugsexcludefilter) in the
`sterling` block. You don't have to change the file itself.

The `spotbugs { excludeFilter }` setting still works for a SpotBugs task you
register yourself, such as `spotbugsTest`. To keep it for that task, set both,
and the warning stops. The warning appears when Gradle configures the build, so
you won't see it again when the configuration cache is reused.

### stlBugsBaseline without a baseline file

```text
stlBugsBaseline writes the baseline spotbugsMain reads, and none is set. Set sterling { spotbugs { baselineFile = file("config/spotbugs/baseline.xml") } }, then run it again.
```

The baseline has no default path. Set one, then run `stlBugsBaseline` (see
[SpotBugs baseline](spotbugs.md#spotbugs-baseline)).

## Coverage

### No test ran with coverage

```text
No test ran with coverage. Add a test or, if another module tests this one, name it with dependencies { sterlingTestedBy(project(":...")) }. To stop checking coverage here, set sterling { coverage { enabled = false } }.
```

With `coverage.newCodeFrom` set, the same problem gives this message:

```text
There is no coverage report, so the lines changed since origin/main can't be measured: no test ran with coverage. Run the tests, or check that coverage.enabled and coverage.testTasks match the tests that run.
```

The module has code and a threshold above 0, but no test ran. If another module
tests it, add that module (see [Tests in another
module](coverage.md#tests-in-another-module)). If there's nothing to test, as in
a module of constants, turn coverage off.

### Another module has no coverage data

```text
sterlingTestedBy names :integration-tests, which has no coverage data to share. Apply the java and dev.balakmran.sterling plugins there.
```

The testing module measures coverage through Sterling, so it needs both plugins
too.

### newCodeFrom names a reference git can't find

```text
sterling.coverage.newCodeFrom is origin/main, which git can't find. Fetch it, or set the setting to a reference that exists. To check the whole project instead, leave it unset.
```

The message names the setting that has the reference: `errorProne.newCodeFrom`,
`spotbugs.newCodeFrom`, or `coverage.newCodeFrom`. If you didn't set it, the
value comes from the `sterling.newCodeFrom` property.

CI checkouts usually fetch only the commit being built. Fetch the base branch
before the build (`git fetch origin main`), or check out with `fetch-depth: 0`
in GitHub Actions.

### newCodeFrom in a shallow clone

```text
sterling.coverage.newCodeFrom is origin/main. This is a shallow clone, which has no history back to where it left origin/main. Fetch the full history (in GitHub Actions, `fetch-depth: 0` on checkout). To check the whole project instead, leave it unset.
```

The new-code checks compare with the merge base, so the clone needs the history
back to it. If the clone isn't shallow, the message says instead that the branch
and the reference have no common history, which means they came from unrelated
repositories.

### newCodeFrom outside a git work tree

```text
sterling.coverage.newCodeFrom needs a git work tree, and /work/build-dir isn't in one. To check the whole project instead, leave it unset.
```

The build runs from a copy without `.git`, such as a source archive or a Docker
build context that excludes it. Leave `newCodeFrom` unset there, or pass it only
in builds that run from a clone.
