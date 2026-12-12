# Coverage

- **Task:** `stlCov`, which runs the tests and fails if coverage is below the
  thresholds
- **Version:** JaCoCo 0.8.16, [or another you
  choose](tools.md#using-a-different-tool-version)
- **Profiles:** off in `LENIENT`. `STANDARD` needs 80% instruction and 70%
  branch coverage, and `STRICT` 95% and 85%
- **Fixes:** none automatic: add tests, or hold only [new
  code](#new-code-coverage) to the thresholds
- **Report:** `build/reports/jacoco/test/html/index.html` and
  `jacocoTestReport.xml`, and the [findings file](tools.md#the-findings-file)
- **Turn off:** `sterling { coverage { enabled = false } }`, though `stlCheck`
  still runs the tests

Coverage is measured on every `Test` task in the project: `test`, and any
JVM test suite such as `integrationTest`. `stlCov` runs them all, combines
their execution data in `jacocoTestReport`, and fails if coverage is below the
profile's thresholds (80% instruction and 70% branch in `STANDARD`). To
override them:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        instruction = 60
        branch = 50
    }
}
```

To count only some test tasks, name them in `coverage.testTasks`; the others
run without the JaCoCo agent. With coverage off, no test task gets the agent at
all, but `stlCheck` still runs the same test tasks, so a failing test always
fails the gate.

## Code without tests

A module with code and no tests is 0% covered, so `stlCov` fails, as it does with
one empty test. Add a test, or set both thresholds to 0.

If the tests live in another module, [name that module](#tests-in-another-module).
To stop checking coverage in a module, turn it off there:

```kotlin title="build.gradle.kts"
sterling { coverage { enabled = false } }
```

A module with nothing to measure, such as one with only interfaces, passes. So does
`-x test`: leaving the tests out of a build leaves this check out too, unless an
earlier run left coverage data to check. A test task a build script disables
(`enabled = false`) is different: it counts as no tests.

## Tests in another module

Coverage is checked per module, and by default only a module's own tests count. When
another module tests this one, name it in `sterlingTestedBy`:

```kotlin
// core/build.gradle.kts
dependencies {
    sterlingTestedBy(project(":integration-tests"))
}
```

`:core:stlCov` then runs the tests of `:integration-tests` and counts what they cover
in `:core`, beside `:core`'s own tests. New-code coverage counts them too.

- Both modules apply Sterling and the `java` plugin; otherwise `stlCov` fails and says
  so.
- `coverage.testTasks` in the testing module decides which of its test tasks count.
  With coverage off there, none do.
- The thresholds and excludes are `:core`'s, and the coverage of `:integration-tests`
  itself doesn't change.
- Only the modules you name count, not the ones they name in turn. Two modules can name
  each other.
- `:core:test` never runs the other module's tests; only `stlCov` and the tasks behind
  it do. Leaving them out with `-x :integration-tests:test` works like leaving out the
  module's own.

`stlInfo` shows the modules, as in `tested by :integration-tests`.

## What is left out

- **Generated sources:** classes compiled from generated sources are always
  left out of the report and the verification, the same classes SpotBugs
  skips, from source directories under `build/generate*` (OpenAPI generators
  and the like) and annotation processors' output (MapStruct and others), each
  with its nested classes. `stlGeneratedClasses` lists them in
  `build/sterling/generated-classes.txt`. There's no setting for this: JaCoCo
  can't filter by source path, and the `@Generated` those generators add
  (`javax` or `jakarta`) is kept only in source, where JaCoCo can't see it.
- **Spring Boot main class:** with `org.springframework.boot` applied, the
  application's main class is left out too, with its nested classes: the class
  Spring Boot's `resolveMainClassName` finds, or the one
  `springBoot { mainClass }` names. Tests rarely run its `main` method, and
  every Boot service used to need an exclude for it.
- **`@Generated` annotations:** JaCoCo ignores classes and methods annotated
  with any annotation whose name contains `Generated` and that's kept in the
  class file (`@Retention(CLASS)` or `RUNTIME`), such as one of your own. It's
  Java's equivalent of `# pragma: no cover`.
- **Custom exclusions:** for generated or legacy code elsewhere, add patterns
  matching class files under the classes directory:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        excludes.add("com/example/Legacy*")
    }
}
```

> [!TIP]
> End `coverage.excludes` patterns with `*`: nested and anonymous classes
> compile to their own files, such as `Legacy$1.class`, which
> `com/example/Legacy.class` alone would miss.

## What the agent instruments

JaCoCo's agent instruments only the classes your build compiles: this module's, and
those of the modules its tests load. By default it would rewrite every class the tests
load, Spring's and Hibernate's included, and the report would then ignore them, which on
a Spring Boot service is most of what coverage adds to a test run. The report and the
thresholds don't change.

The agent still instruments everything when one of your classes has no package. A
report of your own that measures a library needs that library instrumented, so name what
to include; Sterling leaves a list you set alone:

```kotlin title="build.gradle.kts"
tasks.test {
    extensions.configure<JacocoTaskExtension> { includes = listOf("*") }
}
```

## Lombok

Lombok 1.18.34 and later mark the code they write with `@lombok.Generated`, so
getters, `equals`, builders and the rest don't count against coverage. On an
older Lombok, turn it on in a `lombok.config` at the project root:

```properties title="lombok.config"
config.stopBubbling = true
lombok.addLombokGeneratedAnnotation = true
```

> [!WARNING]
> Don't turn `@lombok.Generated` off with
> `lombok.addLombokGeneratedAnnotation = false`: Error Prone skips its warnings
> in generated code and NullAway relies on the annotation to leave Lombok's
> code unchecked.

NullAway's Lombok support is best effort: `@Builder`, `@Data`, `@Value` and
`@Builder.Default` on a `@Nullable` field work in `@NullMarked` code. A builder
class you write yourself for `@Builder` to fill in needs `@NullUnmarked`; see
[Null checking](nullaway.md#lombok).

## New-code coverage

A service at 35% coverage can't pass an 80% threshold, and lowering the
threshold to 35% lets new code in untested. Set `coverage.newCodeFrom` to a git
reference and `stlCov` measures only the lines changed since it, against the same
`coverage.instruction` and `coverage.branch` thresholds:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        newCodeFrom = "origin/main"
    }
}
```

CI can pass the base branch via `-Psterling.coverage.newCodeFrom=origin/main`
without editing the build script. The setting defaults to that property; a value
in the build script wins over it. `format.ratchetFrom` doesn't set it, so a
project that ratchets formatting too sets both.

> [!IMPORTANT]
> A reference git can't read **fails the build** rather than passing it: a
> missing ref (fetch it or fix the setting), a shallow clone without history
> back to the merge base (check out with `fetch-depth: 0` in GitHub Actions,
> or fetch the base branch), or a project outside a git work tree. A project in
> a subdirectory of the repository works; paths print relative to the root
> project.

- **Which lines are new.** The lines on the new side of a diff from the merge base
  of the reference and `HEAD` to the working tree. That counts commits on this
  branch, uncommitted edits and files git doesn't track yet, and leaves out files
  `.gitignore` names (even ones already tracked) and whatever the reference's branch
  gained after the branch point. A renamed file counts only the lines edited in it,
  committed or not. A line that differs only in its line ending or trailing blanks
  isn't changed, so a Windows checkout that writes CRLF isn't all new.
- **Beside `format.ratchetFrom`.** Both start from the merge base of the reference
  and `HEAD` and look at the working tree, but Spotless's ratchet judges whole files
  (a renamed file is all new), counts tracked files `.gitignore` names, and quietly
  uses the reference's own tree when a shallow clone has no merge base. New-code
  coverage counts lines, follows renames, and fails there, as above.
- **What is measured.** The instructions and branches JaCoCo reports on those
  lines, in the same classes as the overall check: generated classes, the Spring
  Boot main class and `coverage.excludes` stay out. Comments, imports, blank
  lines and test sources have no instructions, so a change to them passes.
- **No code, no check.** A change with no changed line that has an instruction or
  a branch passes if the module has tests, and says so: `New code since origin/main (merge base 1a2b3c4):
  no changed lines with code`.
- **The task.** `stlCov` runs `stlCovNewCode` instead of
  `jacocoTestCoverageVerification`, so the overall figure no longer fails the
  build. Run `jacocoTestCoverageVerification` yourself to check both, or set a
  floor (below).
- **Failures** name the lines, at most 50, then how many more:

    ```text
    New code since origin/main (merge base 1a2b3c4) is below the thresholds:
      instruction: 40.0% (4 of 10; below minimum 80%)
      branch: 50.0% (1 of 2; below minimum 70%)
    src/main/java/com/example/Foo.java:42 [JaCoCo:INSTRUCTION] new line not covered
    src/main/java/com/example/Foo.java:57 [JaCoCo:BRANCH] new line: 1 of 2 branches missed
    ```

    Only a counter below its threshold lists lines. They're also reported through
    Gradle's Problems API with their file and line.

- **No tests, no pass.** When `main` has code and no test ran, `stlCovNewCode` fails
  even if no line of `main` changed, so deleting every test fails the gate (see
  [Code without tests](#code-without-tests)).
- **No report, no pass.** `-x test` leaves no coverage report. If a changed file is
  one of main's sources, `stlCovNewCode` then fails saying so. With both thresholds
  at 0 there's nothing to enforce, so it passes and says there was no report.

### A floor for the whole project

New-code coverage alone lets the overall figure fall: deleting tests changes no
line of `main`, so it passes. `coverage.instructionFloor` sets a minimum for the
whole project's instruction coverage while `newCodeFrom` is set. Set it a little
under today's figure:

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        newCodeFrom = "origin/main"
        instructionFloor = 55
    }
}
```

`stlCovNewCode` then prints the whole project's figure after the new code's, and
fails when it's below the floor:

```text
New code since origin/main (merge base 1a2b3c4): no changed lines with code
Whole project: instruction 48.2% (2410 of 5000; below floor 55%)
```

Without `newCodeFrom` the floor does nothing, since `coverage.instruction` already
applies to the whole project. `stlInfo` says so, adding
`instructionFloor 55% has no effect without newCodeFrom` to its coverage line.
With the tests left out, as with `-x test`, there's no report, so the floor
isn't checked, as the whole-project thresholds aren't.
