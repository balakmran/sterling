# Tasks

## Sterling's tasks

These tasks are all in the `sterling` group:

| Task | What it does |
|---|---|
| `stlFmt` | Formats Java sources in place. |
| `stlFix` | Applies Error Prone's fixes to the sources, then formats them. It changes code, so it can't run in the same build as the verification tasks. |
| `stlFmtCheck` | Fails if any source isn't formatted. |
| `stlLint` | Compiles every source set (main, test, and any others such as `integrationTest`) with Error Prone and NullAway. When `errorProne.newCodeFrom` is set, only findings on code changed since a git reference fail it. |
| `stlBugs` | Runs SpotBugs on the main classes. When `spotbugs.newCodeFrom` is set, only findings on code changed since a git reference fail it. |
| `stlBugsBaseline` | Writes every SpotBugs finding to `spotbugs.baselineFile`, the [baseline](spotbugs.md#spotbugs-baseline) that `stlBugs` reads. It changes a file, so `stlCheck` never runs it. |
| `stlCov` | Runs the tests and fails if coverage is below the thresholds. It checks the whole project or, when `coverage.newCodeFrom` is set, the lines changed since a git reference. |
| `stlCheck` | Runs the tests, `stlFmtCheck`, `stlLint`, `stlBugs`, and `stlCov`. `check` depends on it unless `attachToCheck` is off. |
| `stlInfo` | Prints Sterling's resolved settings. `--json` prints them as one line of JSON per project. |

> [!NOTE]
> Sterling also has internal tasks that aren't in a group. You don't need to run
> them yourself. `stlFindings` writes the [findings
> file](tools.md#the-findings-file) after each compile task and after the
> verification tasks. `compileJava` runs `stlToolchainCheck`, every compile task
> runs `stlErrorProneLoader`, and `spotbugsMain` runs `stlSpotbugsFilter`.
> `stlLintNewCode`, `stlBugsNewCode`, and `stlCovNewCode` do the checking when
> that tool's `newCodeFrom` is set.
>
> `stlSec` and `stlSecBaseline` are the names `stlBugs` and `stlBugsBaseline`
> had before 0.9.0. They aren't in a group either. They run the new tasks and
> print a warning, and they will be removed in a later minor release, which
> the upgrade notes will name.

When a tool is off, its task does nothing, but `stlCheck` still runs the tests
when coverage is off. The tools' original tasks (`spotlessApply`,
`spotbugsMain`, `jacocoTestReport`, and so on) keep working. None of them is
attached to `check`, only `stlCheck` is.

![check runs stlCheck, which runs the tests, stlFmtCheck, stlLint, stlBugs, and stlCov. Each of those stl tasks runs the tool's task. stlFmt and stlFix change sources, so the gate never runs them.](assets/tasks.svg)

## What stlInfo prints

`./gradlew stlInfo` prints Sterling's settings after applying the profile, the
`sterling.profile` property, and the `sterling { }` block. Settings made through
a tool's DSL, such as `spotbugs { effort = ... }` or `options.errorprone { }`,
still apply but aren't shown (see [Configuring the tools
directly](configuration.md#configuring-the-tools-directly)). The exception is a
tool version the project chose, which is marked `(project override)`:

```
Sterling 0.14.0
Project:              orders
Profile:              STANDARD
Gate wired to check:  yes
Daemon JVM:           25
Java toolchain:       25
Formatting:           on   (google-java-format 2.0.0 via Spotless 8.12.0)
Error Prone:          on   (2.54.0; warnings are not errors; 1 check disabled)
NullAway:             on   (0.14.4; JSpecify 1.0.1; @NullMarked code only; 3 of 7 main packages @NullMarked)
SpotBugs:             on   (4.10.5; effort default; medium confidence and up)
Coverage:             on   (JaCoCo 0.8.16; instruction >= 80%, branch >= 70%; test, integrationTest; Spring Boot main class excluded; 1 exclude)
```
