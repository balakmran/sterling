# Versions and reports

Each tool has a page of its own:

| Page | What it covers |
|---|---|
| [Formatting](formatting.md) | google-java-format through Spotless, and what is left unformatted |
| [Error Prone](error-prone.md) | Errors and warnings, generated code, Spring Boot AOT, and fixes with `stlFix` |
| [NullAway](nullaway.md) | Marking packages `@NullMarked`, and NullAway with Spring |
| [SpotBugs](spotbugs.md) | What it analyses, your own exclusions, and a baseline of known findings |
| [Coverage](coverage.md) | JaCoCo's thresholds, what is left out, and coverage of new code only |

This page covers what they share: versions, reports, console output and
suppressing a finding.

## Pinned tool versions

Sterling configures these versions of each tool:

| Tool | Version |
|---|---|
| google-java-format | 2.0.0 |
| Spotless | 8.12.0 |
| Error Prone | 2.53.0 |
| NullAway | 0.14.4 |
| JSpecify | 1.0.1 |
| SpotBugs | 4.10.5 |
| JaCoCo | 0.8.16 |

Spotless is the Gradle plugin that runs google-java-format. It's on the
build script classpath rather than downloaded, so a build that also asks
for a newer Spotless gets that one: Gradle picks the higher version.

## Using a different tool version

Every tool except google-java-format can be moved to another version than
Sterling pins, newer or older. This is supported: Sterling then leaves its
own version out, and `stlInfo` marks the tool's version
`(project override)`.

| Tool | How |
|---|---|
| Error Prone | `errorprone("com.google.errorprone:error_prone_core:<version>")` in `dependencies { }` |
| NullAway | `errorprone("com.uber.nullaway:nullaway:<version>")` |
| JSpecify | `compileOnly("org.jspecify:jspecify:<version>")` |
| SpotBugs | `spotbugs { toolVersion = "<version>" }` |
| JaCoCo | `jacoco { toolVersion = "<version>" }` |

A dependency declared without a version, as from a platform, shows as
`managed (project override)`. google-java-format can't be overridden: it's
the one tool whose upgrade rewrites code, and its pin is what makes
`stlFmtCheck` agree on every machine.

Remove an override once Sterling pins that version or a later one; the
release notes of a Sterling release that raises a tool say so.

## What an upgrade can change

Sterling's version number says whether upgrading it can fail a build that
changed nothing:

- **Minor release** (0.1.x to 0.2.0): may raise Error Prone, NullAway,
  SpotBugs or google-java-format. A new Error Prone or NullAway can add
  checks, a new SpotBugs can find more, and a new google-java-format can
  reformat code. The changelog says what may newly fail. Before 1.0, a minor
  release may also change a setting or a profile default.
- **Patch release** (0.1.0 to 0.1.1): fixes, and bumps that can't change
  findings, such as JSpecify or JaCoCo.

Pin Sterling's version, and take minor releases on purpose: in their own
pull request, with `stlFmt` run and any new findings fixed or disabled. Each
release's changes are in [Upgrading Sterling](upgrading.md).

## Where the reports are

| Tool | Output |
|---|---|
| google-java-format | `stlFmtCheck` lists the unformatted files; `stlFmt` fixes them |
| Error Prone and NullAway | The compiler output of every source set's compile task, and the [findings file](#the-findings-file) |
| SpotBugs | `build/reports/spotbugs/main.html`, `main.xml` and `main.sarif`, and the [findings file](#the-findings-file) |
| JaCoCo | `build/reports/jacoco/test/html/index.html` and `jacocoTestReport.xml`, and the [findings file](#the-findings-file) |

## Reading Sterling's output

Error Prone and NullAway findings are javac's own diagnostics, which IDEs,
CI and coding agents already parse:

```text
/work/repo/src/main/java/app/App.java:11: error: [NullAway] dereferenced expression 'find()' is @Nullable
```

SpotBugs and JaCoCo findings print one per line in Sterling's console format,
version 1:

```text
<path>[:<line>] [<Tool>:<Rule>] <message>
```

The path is the source file's, relative to the root project and with `/`
separators, so it opens from the repository root. The line is left out when a
finding has none, as with coverage. `stlInfo --json` reports the version as
`consoleFormat`. Changing the shape of a printed line raises it, and the
[upgrade notes](upgrading.md) say so.

To turn these lines and javac's into pull request annotations in GitHub
Actions, copy [`sterling-problem-matcher.json`](sterling-problem-matcher.json)
to `.github/` in your repository, and register it in a step before the build:

```bash
echo "::add-matcher::.github/sterling-problem-matcher.json"
```

SpotBugs findings and coverage shortfalls are also reported through Gradle's
Problems API, as problems in a `Sterling` group, so they appear in
`build/reports/problems/problems-report.html` with the javac diagnostics Gradle
already lists there. Each SpotBugs finding has its file and line and its rank
and priority, and the report lists all of them, not only the 50 the console
prints. A coverage shortfall ends with its project's name, such as
`in project ':api'`, so a multi-module report tells the modules apart. The API
is incubating: if a Gradle release changes it, Sterling logs that at info level
and the console lines, which this doesn't replace, are unaffected. From Gradle
9.7 on, every problem a plugin reports shows as a warning in that report,
whatever its severity.

With `--warning-mode=all`, or `org.gradle.warning.mode=all` in
`gradle.properties`, Gradle also prints each of these problems to the console, so
every SpotBugs and coverage finding shows twice: once as the line above, once as
`Problem found: ...` with an absolute path. The problem matcher reads only the
first.

When `stlBugs` or `stlCov` fails, the console says why, so neither report has
to be opened first:

- **SpotBugs** (`stlBugsSummary`, after `spotbugsMain`): one line per finding,
  `src/main/java/com/example/Foo.java:42 [SpotBugs:NP_NULL_ON_SOME_PATH] message`,
  at most 50, then `... and N more:` with the HTML report's path.
- **JaCoCo** (`stlCovSummary`, after a failed verification): the measured
  instruction and branch coverage against the thresholds, then, for each one
  below its threshold, the ten source files with the most missed instructions
  or branches, such as
  `src/main/java/com/example/Foo.java [JaCoCo:INSTRUCTION] 12 of 40 missed` or
  `src/main/java/com/example/Foo.java [JaCoCo:BRANCH] 3 of 8 missed`
  (a class whose source isn't found keeps its package path). When no test ran,
  the last line says so and what to do. It prints
  nothing when the verification passes.
- **New-code coverage** (`stlCovNewCode`, with `coverage.newCodeFrom` set): the
  measurements, then up to 50 uncovered lines, each
  `src/main/java/com/example/Foo.java:42 [JaCoCo:INSTRUCTION] new line not covered`
  or `[JaCoCo:BRANCH] new line: 1 of 2 branches missed`, then `... and N more`.
  The path and line match javac's format, so the problem matcher annotates them.

Neither changes the outcome: `spotbugsMain` and the verification fail as
they always did.

## The findings file

Each module that applies `java` gets `build/sterling/findings.json`, what the
gate found, for a coding agent or a CI step to read without parsing the
console. `stlInfo --json` names it in its `findings` key.

```json
{
  "schemaVersion": 1,
  "sterling": "0.9.0",
  "project": ":core",
  "profile": "STANDARD",
  "notCompiled": [],
  "findings": [
    {
      "tool": "NullAway",
      "rule": "NullAway",
      "severity": "error",
      "file": "src/main/java/app/U.java",
      "line": 5,
      "message": "dereferenced expression 'g.get()' is @Nullable",
      "task": ":core:compileJava",
      "stale": false
    }
  ]
}
```

| Field | Meaning |
|---|---|
| `tool` | `ErrorProne`, `NullAway` (`RequireExplicitNullMarking` too), `javac`, `SpotBugs` or `JaCoCo` |
| `rule` | Check, lint key, bug pattern or counter (`removal`, `NP_ALWAYS_NULL`, `BRANCH`); `null` for a javac error or warning without one (such as a missing symbol or annotation processor warning) |
| `severity` | `error` (fails the gate) or `warning` (`LENIENT` makes every compile finding a warning; `errorProne.warningsAsErrors` makes every one an error; SpotBugs and coverage are always `error`) |
| `file` | Source path relative to the module with `/` separators (matching `stlInfo --json` report paths); `null` for coverage totals or unlocated sources |
| `line` | 1-based line number, or `null` for a coverage file, coverage total or unlocated SpotBugs finding |
| `message` | First line of javac's diagnostic, or the console line's message for SpotBugs and coverage |
| `task` | Task that ran the tool: the compile task, `spotbugsMain`, `jacocoTestCoverageVerification`, or `stlCovNewCode` while `coverage.newCodeFrom` is set |
| `profile` | The module's profile in the build that wrote the file |
| `notCompiled` | Module compile tasks with sources that have never run (their findings aren't known) |
| `stale` | `true` for a compile finding whose compile didn't run since and whose `severity` this build's settings could change |

- **Paths and `notCompiled` details:** `file` is relative to the module
  (`projectDir` in `stlInfo --json` is the module relative to root), or
  absolute for a file outside the module; for a coverage file whose source
  isn't found, the message starts with its package path instead. (Console
  SpotBugs and coverage lines are relative to root.) `notCompiled` lists tasks
  such as `:core:compileJava` skipped when another module failed in the first
  build, so an empty `findings` doesn't mean the module is clean; once a
  compile has run, its last findings stay in the file.
- **When findings go `stale`:** happens after a change of profile when another
  module's failure skipped the compile; compile again to refresh it.
  `warningsAsErrors` makes every compile finding an error and
  `errorsAsWarnings` every Error Prone and NullAway one a warning, so a
  finding that already has that severity stays fresh (an error made under
  `STANDARD` isn't stale under `STRICT`). SpotBugs and coverage findings are
  never stale (`error` on every profile); any left by a `spotbugsMain` that
  didn't run are about the classes that run analysed.
- **No caps:** the file includes every SpotBugs finding and every uncovered new
  line (the console caps at 50), plus the same ten files for whole-project
  coverage; when `coverage.instructionFloor` fails, `stlCovNewCode` also adds
  the ten files with the most missed instructions. Unmeasurable coverage (no
  test ran, missing report, or unreadable `coverage.newCodeFrom`) is recorded as
  a `JaCoCo` finding with no rule, file or line.
- **Generated code and disabled tools:** code under `build/generate*` or
  written by an annotation processor adds its compile errors, and its warnings
  only while `warningsAsErrors` makes them errors. A tool that's off adds
  nothing, even when its old report is still in `build/`.
- **Sorted and deduplicated:** findings are sorted by file, line, tool, rule
  and message, one per line, so two runs with the same findings write the same
  file. A compile's or SpotBugs' identical findings are listed once, so the file
  can have fewer than javac's `"N warnings"` or the SpotBugs lines on the
  console. A clean run writes `"findings":[]`.

### How findings stay fresh

`stlFindings`, an internal task, writes the file after every source set's
compile task, `spotbugsMain`, the coverage tasks, and `stlLint`, `stlBugs`,
`stlCov` and `stlCheck`, including when one fails, with or without
`--continue`. With `--continue`, it also runs in a module whose compile another
module's failure skipped.

- **Incremental and cached compiles:** Sterling keeps each compile's findings
  as one of its outputs, so an up-to-date or cached compile preserves them. An
  incremental compile reports only the sources it recompiles, and Sterling
  keeps the other sources' findings so the file matches a full compile.
- **Failed compiles and deletions:** after a failed compile, the file updates
  findings for the recompiled files (or replaces all of them when compiler
  arguments changed, as with the profile) and drops deleted files' findings.
  Fixing or reverting the change brings back what a successful compile reports.
- **`stlFix`:** its compile records nothing, since it patches code and hides
  warnings.

### Locales and diagnostic caps

javac prints `error` and `warning` in the JVM's language, with German, Japanese
and Simplified Chinese translations alongside English (other locales print
English). Sterling recognises all four, so the findings file and
`warningsAsErrors` work in each; messages stay in javac's language.

javac stops printing after 100 errors and 100 warnings; Sterling raises both
caps to 10,000, so the console and the file list them all.

### Every module's file

In a multi-module build each module writes its own file. `stlInfo --json`
prints one line per module, so this lists every file, relative to the root:

```bash
./gradlew -q stlInfo --json | jq -r 'select(.findings) | "\(.projectDir)/\(.findings)"'
```

A module without the `java` plugin has no `projectDir` or `findings` key, and
no file.

Each output names a source file from its own base, so join a path to the right
directory before opening it:

| Output | Paths are |
|---|---|
| javac's diagnostics: Error Prone, NullAway and javac | Absolute |
| The console's SpotBugs and coverage lines | Relative to the root project |
| `file` in the findings file | Relative to the module, `projectDir` in `stlInfo --json` |
| The report paths in `stlInfo --json` | Relative to the module |

## Suppressing one finding

Fix the code when you can. When a finding is wrong, or right but not worth
the change, suppress that one finding rather than turning a check off:

| Tool | How |
|---|---|
| Error Prone | `@SuppressWarnings("CheckName")` on the method, field or class, with the check name from the finding |
| NullAway | `@SuppressWarnings("NullAway")`, or `@Nullable` where null really is allowed |
| SpotBugs | `@SuppressFBWarnings(value = "PATTERN", justification = "...")`, from `compileOnly("com.github.spotbugs:spotbugs-annotations:4.10.5")`; or a `<Match>` in `spotbugs.excludeFilter` |
| Coverage | An annotation of your own whose name contains `Generated`, kept in the class file (`@Retention(CLASS)`); or `coverage.excludes` for whole classes |

To turn a check off everywhere, see
[Check severities](error-prone.md#check-severities): `errorProne { disable("CheckName") }`,
or `spotbugs.excludeFilter` for a SpotBugs pattern.
