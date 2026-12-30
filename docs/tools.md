# Versions and reports

Each tool has a separate page:

| Page | What it covers |
|---|---|
| [Formatting](formatting.md) | google-java-format through Spotless, and what isn't formatted |
| [Error Prone](error-prone.md) | Errors and warnings, generated code, Spring Boot AOT, and fixes with `stlFix` |
| [NullAway](nullaway.md) | Marking packages `@NullMarked`, and NullAway with Spring |
| [SpotBugs](spotbugs.md) | What it analyzes, custom exclusions, and a baseline of known findings |
| [Coverage](coverage.md) | JaCoCo thresholds, what is excluded, and coverage of new code only |

This page covers what they have in common: versions, reports, console output,
and suppressing a finding.

## Pinned tool versions

Sterling pins these versions:

| Tool | Version |
|---|---|
| google-java-format | 2.0.0 |
| Spotless | 8.12.0 |
| Error Prone | 2.54.0 |
| NullAway | 0.14.4 |
| JSpecify | 1.0.1 |
| SpotBugs | 4.10.5 |
| JaCoCo | 0.8.16 |

Spotless is the Gradle plugin that runs google-java-format. It's on the build
script classpath, so if your build also asks for a newer Spotless, Gradle picks
the newer one.

## Using a different tool version

You can use a newer or older version of any tool except google-java-format.
Sterling then doesn't add its pinned version, and `stlInfo` marks the tool's
version `(project override)`.

| Tool | How |
|---|---|
| Error Prone | `errorprone("com.google.errorprone:error_prone_core:<version>")` in `dependencies { }` |
| NullAway | `errorprone("com.uber.nullaway:nullaway:<version>")` |
| JSpecify | `compileOnly("org.jspecify:jspecify:<version>")` |
| SpotBugs | `spotbugs { toolVersion = "<version>" }` |
| JaCoCo | `jacoco { toolVersion = "<version>" }` |

A dependency declared without a version, such as one from a platform, shows as
`managed (project override)`. You can't override google-java-format, because
upgrading it rewrites code, and pinning it makes `stlFmtCheck` give the same
result on every machine.

Remove an override once Sterling pins that version or a later one. The release
notes mention it when a release raises a tool's version.

## What an upgrade can change

Sterling's version number tells you whether an upgrade can fail a build with no
code changes:

- **Minor release** (0.1.x to 0.2.0): can raise Error Prone, NullAway, SpotBugs,
  google-java-format, or JaCoCo. New versions can add checks, find more bugs,
  format code differently, or count coverage differently, and the changelog
  lists what may newly fail. Before 1.0, a minor release can also change a
  profile default, or rename or remove a setting or task that has printed a
  deprecation warning for at least one minor release.
- **Patch release** (0.1.0 to 0.1.1): contains fixes, and version bumps that
  can't change findings, such as JSpecify.

Pin Sterling's version and upgrade to each minor release in a separate pull
request. Run `stlFmt` there, and fix or disable any new findings. [Upgrading
Sterling](upgrading.md) lists the changes in each release.

## Where the reports are

| Tool | Output |
|---|---|
| google-java-format | `stlFmtCheck` lists the unformatted files, and `stlFmt` fixes them |
| Error Prone and NullAway | The compiler output of every source set's compile task, and the [findings file](#the-findings-file) |
| SpotBugs | `build/reports/spotbugs/main.html`, `main.xml`, and `main.sarif`, and the [findings file](#the-findings-file) |
| JaCoCo | `build/reports/jacoco/test/html/index.html`, `jacocoTestReport.xml`, and the [findings file](#the-findings-file) |

## Reading Sterling's output

Error Prone and NullAway findings are regular javac diagnostics, which IDEs, CI,
and coding agents can already parse:

```text
/work/repo/src/main/java/app/App.java:11: error: [NullAway] dereferenced expression 'find()' is @Nullable
```

SpotBugs and JaCoCo findings, and compile findings that fail
[`errorProne.newCodeFrom`](error-prone.md#gating-new-code-only), are printed one
per line in Sterling's console format, version 1:

```text
<path>[:<line>] [<Tool>:<Rule>] <message>
```

The path is relative to the root project and uses `/` separators, so you can
open it from the repository root. Findings without a line, such as coverage,
omit it. `stlInfo --json` reports the format version as `consoleFormat`. If the
shape of a line changes, that version goes up and the [upgrade
notes](upgrading.md) mention it.

To turn these lines and javac's into pull request annotations in GitHub Actions,
copy [`sterling-problem-matcher.json`](sterling-problem-matcher.json) to
`.github/` in your repository and register it in a step before the build:

```bash
echo "::add-matcher::.github/sterling-problem-matcher.json"
```

[Continuous integration](ci.md) has a whole workflow to copy.

Sterling also reports SpotBugs findings and coverage shortfalls through Gradle's
Problems API, in a `Sterling` group. They appear in
`build/reports/problems/problems-report.html` next to the javac diagnostics that
Gradle already lists there. Each SpotBugs finding has its file, line, rank, and
priority, and the report lists all of them, not only the 50 that the console
prints. A coverage shortfall ends with the project's name, such as
`in project ':api'`, so you can tell modules apart.

The Problems API is incubating. If a Gradle release changes it, Sterling logs
that at info level, and the console output isn't affected. From Gradle 9.7 on,
that report shows every problem from a plugin as a warning, whatever its
severity.

With `--warning-mode=all`, or `org.gradle.warning.mode=all` in
`gradle.properties`, Gradle also prints these problems to the console. Every
SpotBugs and coverage finding then shows up twice, once as the line above and
once as `Problem found: ...` with an absolute path. The problem matcher reads
only the first.

When `stlBugs` or `stlCov` fails, the console shows why, so you don't have to
open a report first:

- **SpotBugs** (`stlBugsSummary`, after `spotbugsMain`) prints one line per
  finding, such as
  `src/main/java/com/example/Foo.java:42 [SpotBugs:NP_NULL_ON_SOME_PATH] message`.
  After 50 lines, it prints `... and N more:` with the path of the HTML report.
- **New-code findings** (`stlLintNewCode` and `stlBugsNewCode`, with that tool's
  `newCodeFrom` set) print up to 50 findings on changed code, then one line with
  how many there are, and how many elsewhere would fail without the setting.
  `stlBugsSummary` doesn't run then.
- **JaCoCo** (`stlCovSummary`, after a failed verification) prints the measured
  instruction and branch coverage next to the thresholds. For each one below its
  threshold, it lists the ten source files with the most missed instructions or
  branches, such as
  `src/main/java/com/example/Foo.java [JaCoCo:INSTRUCTION] 12 of 40 missed` or
  `src/main/java/com/example/Foo.java [JaCoCo:BRANCH] 3 of 8 missed`. If it
  can't find a class's source, it prints the package path. If no test ran, the
  last line tells you that and what to do. It prints nothing when the
  verification passes.
- **New-code coverage** (`stlCovNewCode`, with `coverage.newCodeFrom` set)
  prints the measurements and up to 50 uncovered lines, then `... and N more`.
  Each line looks like
  `src/main/java/com/example/Foo.java:42 [JaCoCo:INSTRUCTION] new line not covered`
  or ends with `[JaCoCo:BRANCH] new line: 1 of 2 branches missed`. The path and
  line match javac's format, so the problem matcher annotates them.

The summaries don't change the outcome. `spotbugsMain` and the verification
still fail as usual.

## The findings file

Each module that applies `java` gets a `build/sterling/findings.json` with
everything the gate found, so a coding agent or CI step doesn't have to parse
the console. `stlInfo --json` gives its path in the `findings` key, and
[`findings.v1.schema.json`](schemas/findings.v1.schema.json) is its JSON
Schema. As with `stlInfo --json`, keys are only added within a
`schemaVersion`.

```json
{
  "schemaVersion": 1,
  "sterling": "0.13.0",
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
      "stale": false,
      "newCode": null,
      "helpUri": "https://github.com/apache/nullaway/wiki/Error-Messages"
    }
  ]
}
```

| Field | Meaning |
|---|---|
| `tool` | `ErrorProne`, `NullAway` (including `RequireExplicitNullMarking`), `javac`, `SpotBugs`, or `JaCoCo` |
| `rule` | Check, lint key, bug pattern, or counter (`removal`, `NP_ALWAYS_NULL`, `BRANCH`). `null` for a javac error or warning without one, such as a missing symbol or an annotation processor warning |
| `severity` | `error` (fails the gate) or `warning`. `LENIENT` makes every compile finding a warning, and `errorProne.warningsAsErrors` makes every one an error. SpotBugs and coverage are always `error`. With a tool's `newCodeFrom` set, its findings on old code are `warning` instead, unless javac couldn't compile them |
| `file` | Source path relative to the module, with `/` separators, like the report paths in `stlInfo --json`. `null` for coverage totals and sources that can't be located |
| `line` | 1-based line number. `null` for a coverage file, a coverage total, or a SpotBugs finding without a location |
| `message` | First line of javac's diagnostic, or the console line's message for SpotBugs and coverage |
| `task` | Task that ran the tool: the compile task, `spotbugsMain`, `jacocoTestCoverageVerification`, or `stlCovNewCode` when `coverage.newCodeFrom` is set |
| `profile` | The module's profile in the build that wrote the file |
| `notCompiled` | Compile tasks in the module that have sources but have never run, so their findings aren't known |
| `stale` | `true` for a compile finding whose compile hasn't run since, and whose `severity` this build's settings could change |
| `newCode` | Whether the finding is on code changed since the tool's `newCodeFrom`. `null` when that isn't set, or git can't be read |
| `helpUri` | The page that explains the rule: Error Prone's for the check, NullAway's list of messages, or SpotBugs' manual. `null` for javac, JaCoCo and `RequireExplicitNullMarking`, and for a rule Sterling doesn't know, such as one from your own checks |

**Paths.** `file` is relative to the module, and `projectDir` in
`stlInfo --json` is the module relative to the root. A file outside the module
has an absolute path. If a coverage file's source isn't found, the message
starts with its package path instead. Console lines for SpotBugs and coverage
are relative to the root.

**Modules that didn't compile.** `notCompiled` lists tasks such as
`:core:compileJava` that were skipped because another module failed in the first
build. An empty `findings` therefore doesn't always mean the module is clean.
Once a compile has run, its last findings stay in the file.

**Stale findings.** A finding becomes `stale` when you change the profile and
another module's failure skips the compile. Compile again to refresh it.
`warningsAsErrors` makes every compile finding an error, and `errorsAsWarnings`
makes every Error Prone and NullAway finding a warning, so a finding that
already has that severity isn't stale. For example, an error from `STANDARD`
isn't stale under `STRICT`. Setting or unsetting `errorProne.newCodeFrom` makes a
finding stale in the same way, if its severity could differ now. SpotBugs and coverage findings are never stale,
because Sterling works out their severity each time it writes the file. If `spotbugsMain` didn't run, its
findings are about the classes it analyzed last.

**What is included.**

- The file has every SpotBugs finding and every uncovered new line, without the
  console's limit of 50. For whole-project coverage it lists the same ten files
  as the console. When `coverage.instructionFloor` fails, `stlCovNewCode` also
  adds the ten files with the most missed instructions.
- If coverage can't be measured, because no test ran, the report is missing, or
  `coverage.newCodeFrom` is unreadable, the file has a `JaCoCo` finding without
  a rule, file, or line.
- Generated code, under `build/generate*` or from an annotation processor, adds
  its compile errors. It adds warnings only when `warningsAsErrors` makes them
  errors.
- A tool that's off adds nothing, even if its old report is still in `build/`.
- Findings are sorted by file, line, tool, rule, and message, one per line, so
  two runs with the same findings write the same file. Identical findings from a
  compile or from SpotBugs are listed once, so the file can have fewer than
  javac's `"N warnings"` or the console's SpotBugs lines. A clean run writes
  `"findings":[]`.

### How findings stay fresh

An internal task, `stlFindings`, writes the file. It runs after every source
set's compile task, `spotbugsMain`, the coverage tasks, and `stlLint`,
`stlBugs`, and `stlCov`, even when one of them fails. With `--continue`, it also
runs in a module whose compile was skipped because another module failed.

Sterling stores each compile's findings as a task output, so an up-to-date or
cached compile keeps them. An incremental compile reports only the sources it
recompiles. Sterling keeps the findings for the others, so the file matches a
full compile.

After a failed compile, Sterling updates the findings for the recompiled files
and drops those of deleted files. If compiler arguments changed, as they do with
the profile, it replaces all of them. Once you fix or revert the change, the
file shows what a successful compile reports.

SpotBugs and coverage findings are from the last time `spotbugsMain` and the
coverage tasks ran. After `stlLint` alone, they can name lines that have moved or
files you've deleted. Run `stlCheck` to refresh them all.

`stlFix` doesn't record any findings, because its compile patches code and hides
warnings.

### Locales and diagnostic caps

javac prints `error` and `warning` in the JVM's language. It has German,
Japanese, and Simplified Chinese translations, and uses English for other
locales. Sterling recognizes all four, so the findings file and
`warningsAsErrors` work in each. Messages stay in javac's language.

By default, javac stops printing after 100 errors and 100 warnings. Sterling
raises both limits to 10,000, so the console and the file list them all.

### Every module's file

In a multi-module build, each module writes a separate file. `stlInfo --json`
prints one line per module, so this command lists every file, relative to the
root:

```bash
./gradlew -q stlInfo --json | jq -r 'select(.findings) | "\(.projectDir)/\(.findings)"'
```

A module without the `java` plugin has no `projectDir` or `findings` key, and no
file.

The outputs don't all use the same base directory, so join each path to the
right one before you open it:

| Output | Paths are |
|---|---|
| javac diagnostics (Error Prone, NullAway, and javac) | Absolute |
| SpotBugs and coverage lines in the console | Relative to the root project |
| `file` in the findings file | Relative to the module (`projectDir` in `stlInfo --json`) |
| Report paths in `stlInfo --json` | Relative to the module |

## Suppressing one finding

Fix the code when you can. If a finding is wrong, or is right but not worth the
change, suppress that one finding instead of turning the check off:

| Tool | How |
|---|---|
| Error Prone | `@SuppressWarnings("CheckName")` on the method, field, or class, with the check name from the finding |
| NullAway | `@SuppressWarnings("NullAway")`, or `@Nullable` where null is allowed |
| SpotBugs | `@SuppressFBWarnings(value = "PATTERN", justification = "...")`, from `compileOnly("com.github.spotbugs:spotbugs-annotations:4.10.5")`, or a `<Match>` in `spotbugs.excludeFilter` |
| Coverage | An annotation you write whose name contains `Generated`, kept in the class file (`@Retention(CLASS)`), or `coverage.excludes` for whole classes |

To turn a check off everywhere, use `errorProne { disable("CheckName") }` (see
[Check severities](error-prone.md#check-severities)), or
`spotbugs.excludeFilter` for a SpotBugs pattern.
