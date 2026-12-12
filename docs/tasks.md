# Tasks

## Sterling's tasks

All in the `sterling` group:

| Task | What it does |
|---|---|
| `stlFmt` | Formats Java sources in place. |
| `stlFix` | Applies Error Prone's fixes to the sources, then formats them. Changes code, so it can't run in the same build as the verification tasks. |
| `stlFmtCheck` | Fails if any source isn't formatted. |
| `stlLint` | Compiles every source set (main, test, and any others such as `integrationTest`) with Error Prone and NullAway. |
| `stlBugs` | Runs SpotBugs on the main classes. |
| `stlBugsBaseline` | Writes every SpotBugs finding to `spotbugs.baselineFile`, the [baseline](spotbugs.md#spotbugs-baseline) `stlBugs` reads. Changes a file, so `stlCheck` never runs it. |
| `stlCov` | Runs the tests and fails if coverage is below the thresholds, of the whole project or, with `coverage.newCodeFrom` set, of the lines changed since a git reference. |
| `stlCheck` | Runs the tests, `stlFmtCheck`, `stlLint`, `stlBugs` and `stlCov`. `check` depends on it unless `attachToCheck` is off. |
| `stlInfo` | Prints Sterling's resolved settings; `--json` prints them as one line of JSON per project. |

> [!NOTE]
> `stlFindings`, in no group, writes the
> [findings file](tools.md#the-findings-file) after each compile task and after
> the verification tasks. It's internal: run the gate, not it. So are
> Sterling's other tasks in no group, such as `stlToolchainCheck`, which
> `compileJava` runs, `stlErrorProneLoader`, which every compile task runs, and
> `stlSpotbugsFilter`, which `spotbugsMain` runs.
>
> `stlSec` and `stlSecBaseline`, the names `stlBugs` and `stlBugsBaseline` had
> before 0.9.0, are in no group either. They run the new tasks and print a
> warning, and will be removed in 1.0.

A tool that's off makes its task do nothing, though `stlCheck` runs the tests even
with coverage off. The tools' own tasks
(`spotlessApply`, `spotbugsMain`, `jacocoTestReport` and so on) keep working,
but none of them attaches itself to `check`: only `stlCheck` does.

![check runs stlCheck, which runs stlFmtCheck, stlLint, stlBugs, stlCov and the tests, each through the tool's own task; stlFmt and stlFix change sources and stay out of the gate.](assets/tasks.svg)

## What stlInfo prints

`./gradlew stlInfo` prints Sterling's settings, after the profile, the
`sterling.profile` property and the `sterling { }` block have been applied.
Anything set through a tool's own DSL (see
[Configuring the tools directly](configuration.md#configuring-the-tools-directly)), such as
`spotbugs { effort = ... }` or `options.errorprone { }`, still applies but
isn't shown, except a tool version the project chose, which is marked
`(project override)`:

```
Sterling 0.9.0
Project:              orders
Profile:              STANDARD
Gate wired to check:  yes
Daemon JVM:           25
Java toolchain:       25
Formatting:           on   (google-java-format 2.0.0 via Spotless 8.12.0)
Error Prone:          on   (2.53.0; warnings are not errors; 1 check disabled)
NullAway:             on   (0.14.4; JSpecify 1.0.1; @NullMarked code only; 3 of 7 main packages @NullMarked)
SpotBugs:             on   (4.10.5; effort default; medium confidence and up)
Coverage:             on   (JaCoCo 0.8.16; instruction >= 80%, branch >= 70%; test, integrationTest; Spring Boot main class excluded; 1 exclude)
```
