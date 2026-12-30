# Coverage

- **Task:** `stlCov`, which runs the tests and fails if coverage is below the
  thresholds
- **Version:** JaCoCo 0.8.16, [or another you
  choose](tools.md#using-a-different-tool-version)
- **Profiles:** off in `LENIENT`. `STANDARD` requires 80% instruction and 70%
  branch coverage, and `STRICT` requires 95% and 85%
- **Fixes:** no automatic fixes. Add tests, or apply the thresholds only to [new
  code](#new-code-coverage)
- **Report:** `build/reports/jacoco/test/html/index.html`,
  `jacocoTestReport.xml`, and the [findings file](tools.md#the-findings-file)
- **Turn off:** `sterling { coverage { enabled = false } }`, though `stlCheck`
  still runs the tests

Sterling measures coverage on every `Test` task in the project, which means
`test` and any JVM test suite such as `integrationTest`. `stlCov` runs them all,
combines their execution data in `jacocoTestReport`, and fails if coverage is
below the profile's thresholds (80% instruction and 70% branch in `STANDARD`).
To override the thresholds:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        instruction = 60
        branch = 50
    }
}
```

To count only some test tasks, list them in `coverage.testTasks`. The others run
without the JaCoCo agent. When coverage is off, no test task gets the agent, but
`stlCheck` still runs the same test tasks, so a failing test always fails the
gate.

## Code without tests

A module with code and no tests has 0% coverage, so `stlCov` fails. The same
happens with one empty test. Add a test, or set both thresholds to 0.

If the tests live in another module, [add that
module](#tests-in-another-module). To stop checking coverage in a module, turn
it off there:

```kotlin title="build.gradle.kts"
sterling { coverage { enabled = false } }
```

A module with nothing to measure, such as one with only interfaces, passes. A
build with `-x test` passes too, because leaving out the tests also leaves out
this check, unless an earlier run left coverage data to check. Disabling a test
task in a build script (`enabled = false`) is different, and counts as having no
tests.

## Tests in another module

Coverage is checked per module, and by default only the tests in that module
count. If another module tests this one, add it to `sterlingTestedBy`:

```kotlin
// core/build.gradle.kts
dependencies {
    sterlingTestedBy(project(":integration-tests"))
}
```

`:core:stlCov` then runs the tests of `:integration-tests` and counts what they
cover in `:core`, along with `:core`'s tests. New-code coverage counts them too.

- Both modules must apply Sterling and the `java` plugin. Otherwise `stlCov`
  fails with a message that says so.
- `coverage.testTasks` in the testing module decides which of its test tasks
  count. If coverage is off there, none do.
- The thresholds and excludes come from `:core`, and the coverage of
  `:integration-tests` doesn't change.
- Only the modules you list count, not the ones they list in turn. Two modules
  can list each other.
- Only `stlCov` and the tasks it depends on run the other module's tests.
  `:core:test` never does. Skipping them with `-x :integration-tests:test` works
  like skipping the module's tests.

`stlInfo` shows the modules, as in `tested by :integration-tests`.

## What coverage excludes

- **Generated sources:** the report and the verification always exclude the
  generated classes that SpotBugs skips, along with their nested classes. They
  come from source directories under `build/generate*`, such as the output of
  OpenAPI generators, and from annotation processors such as MapStruct.
  `stlGeneratedClasses` lists them in `build/sterling/generated-classes.txt`.
  You can't change this with a setting. JaCoCo can't filter by source path, and
  it can't see the `@Generated` annotation those generators add (`javax` or
  `jakarta`), because that annotation is kept only in source.
- **Spring Boot main class:** when `org.springframework.boot` is applied, the
  application's main class and its nested classes are excluded too, because
  tests rarely run its `main` method. Sterling uses the class that
  `springBoot { mainClass }` sets, or the one that Spring Boot's
  `resolveMainClassName` finds.
- **`@Generated` annotations:** JaCoCo ignores classes and methods with any
  annotation whose name contains `Generated` and that's kept in the class file
  (`@Retention(CLASS)` or `RUNTIME`). You can write one yourself and use it like
  `# pragma: no cover` in Python.
- **Custom exclusions:** for generated or legacy code elsewhere, add patterns
  that match class files under the classes directory:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        excludes.add("com/example/Legacy*")
    }
}
```

> [!TIP]
> End `coverage.excludes` patterns with `*`. Nested and anonymous classes
> compile to separate files, such as `Legacy$1.class`, which
> `com/example/Legacy.class` alone would miss.

## What the agent instruments

Sterling limits JaCoCo's agent to the classes your build compiles, from this
module and the modules its tests load. By default, the agent would rewrite every
class the tests load, including Spring's and Hibernate's, even though the report
ignores them. On a Spring Boot service, that's most of the time coverage adds to
a test run. The report and the thresholds don't change.

The agent still instruments everything if one of your classes has no package. If
you have a custom report that measures a library, the library has to be
instrumented, so list what to include. Sterling doesn't change a list you set:

```kotlin title="build.gradle.kts"
tasks.test {
    extensions.configure<JacocoTaskExtension> { includes = listOf("*") }
}
```

## Lombok

Lombok 1.18.34 and later mark the code they write with `@lombok.Generated`, so
getters, `equals`, builders, and the rest don't count against coverage. With an
older Lombok, turn the annotation on in a `lombok.config` at the project root:

```properties title="lombok.config"
config.stopBubbling = true
lombok.addLombokGeneratedAnnotation = true
```

> [!WARNING]
> Don't turn `@lombok.Generated` off with
> `lombok.addLombokGeneratedAnnotation = false`. Error Prone uses the annotation
> to skip its warnings in generated code, and NullAway uses it to leave Lombok's
> code unchecked.

NullAway's Lombok support is best effort. `@Builder`, `@Data`, `@Value`, and
`@Builder.Default` on a `@Nullable` field work in `@NullMarked` code. If you
write the builder class for `@Builder` yourself, it needs `@NullUnmarked` (see
[NullAway](nullaway.md#lombok)).

## New-code coverage

A service at 35% coverage can't pass an 80% threshold, and lowering the
threshold to 35% lets in new code without tests. If you set
`coverage.newCodeFrom` to a git reference, `stlCov` measures only the lines
changed since that reference, with the same `coverage.instruction` and
`coverage.branch` thresholds:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        newCodeFrom = "origin/main"
    }
}
```

In CI, you can pass the base branch with
`-Psterling.coverage.newCodeFrom=origin/main` instead of editing the build
script (see [Continuous
integration](ci.md#checking-only-what-a-pull-request-changes)). To gate Error
Prone, NullAway, and SpotBugs on the same lines, pass
`-Psterling.newCodeFrom=origin/main`, which sets all of them. A value in the
build script overrides both properties.
`format.ratchetFrom` is a separate setting, so set both if you also ratchet
formatting.

> [!IMPORTANT]
> If git can't read the reference, the build **fails** instead of passing. This
> happens when the ref is missing (fetch it or fix the setting), when a shallow
> clone has no history back to the merge base (use `fetch-depth: 0` in GitHub
> Actions, or fetch the base branch), or when the project is outside a git work
> tree. A project in a subdirectory of the repository works, and its paths print
> relative to the root project.

**Which lines are new.** Sterling diffs the working tree against the merge base
of the reference and `HEAD`, and takes the added and changed lines. That
includes commits on this branch, uncommitted edits, and files git doesn't track
yet. It doesn't include files that `.gitignore` matches, even tracked ones, or
anything added to the reference's branch after the branch point. For a renamed
file, only the edited lines count, committed or not. When a branch adds or
deletes more than 1,000 files, including the ones it renames and edits, every
line of those renamed files counts, unless you raise git's `diff.renameLimit`. A
line that differs only in its line ending or trailing blanks isn't new, so a
Windows checkout that writes CRLF doesn't make every line new. A submodule's
files are compared with the commit it was at in the merge base, and are all new
if its clone doesn't have that commit.

`format.ratchetFrom` starts from the same merge base and also looks at the
working tree, but Spotless checks whole files, so a renamed file is all new. It
also counts tracked files that `.gitignore` matches, and it silently uses the
reference's tree when a shallow clone has no merge base, where new-code coverage
fails.

**What is measured.** Sterling counts the instructions and branches JaCoCo
reports on those lines, in the same classes as the overall check. Generated
classes, the Spring Boot main class, and `coverage.excludes` stay out. Comments,
imports, blank lines, and test sources have no instructions. If no changed line
has an instruction or a branch, the check passes as long as the module has
tests, and prints
`New code since origin/main (merge base 1a2b3c4): no changed lines with code`.

**What runs.** `stlCov` runs `stlCovNewCode` instead of
`jacocoTestCoverageVerification`, so the overall figure no longer fails the
build. To check both, run `jacocoTestCoverageVerification` yourself, or set a
[floor](#a-floor-for-the-whole-project).

**What a failure looks like.** The output lists at most 50 lines, then how many
more there are. Only a counter below its threshold lists lines. They're also
reported through Gradle's Problems API with their file and line:

```text
New code since origin/main (merge base 1a2b3c4) is below the thresholds:
  instruction: 40.0% (4 of 10; below minimum 80%)
  branch: 50.0% (1 of 2; below minimum 70%)
src/main/java/com/example/Foo.java:42 [JaCoCo:INSTRUCTION] new line not covered
src/main/java/com/example/Foo.java:57 [JaCoCo:BRANCH] new line: 1 of 2 branches missed
```

**When there are no tests or no report.** If `main` has code and no test ran,
`stlCovNewCode` fails even if no line of `main` changed, so deleting every test
fails the gate (see [Code without tests](#code-without-tests)). With `-x test`
there is no coverage report, so `stlCovNewCode` fails with a message if one of
main's source files changed. If both thresholds are 0, there's nothing to
enforce, so it passes and prints that there was no report.

### A floor for the whole project

With only new-code coverage, the overall figure can fall. Deleting a test, for
example, doesn't change any line of `main`, so it passes.
`coverage.instructionFloor` sets a minimum for the whole project's instruction
coverage when `newCodeFrom` is set. Set it a little below today's figure:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        newCodeFrom = "origin/main"
        instructionFloor = 55
    }
}
```

`stlCovNewCode` then prints the whole project's figure after the new code's, and
fails if it's below the floor:

```text
New code since origin/main (merge base 1a2b3c4): no changed lines with code
Whole project: instruction 48.2% (2410 of 5000; below floor 55%)
```

The floor does nothing without `newCodeFrom`, because `coverage.instruction`
already applies to the whole project. In that case `stlInfo` adds
`instructionFloor 55% has no effect without newCodeFrom` to its coverage line.
If you skip the tests, for example with `-x test`, there's no report, so neither
the floor nor the whole-project thresholds are checked.
