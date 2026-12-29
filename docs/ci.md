# Continuous integration

On `STANDARD` and `STRICT`, `./gradlew build` runs the whole gate, so CI doesn't
need a separate step for each tool. This page has a GitHub Actions workflow to
copy, and what to change for other setups.

## A GitHub Actions workflow

```yaml title=".github/workflows/ci.yml"
name: CI

on:
  pull_request:
  push:
    branches: [main]

permissions:
  contents: read

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v7
        with:
          fetch-depth: 0 # only needed to check new code or changed files
          persist-credentials: false

      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: 25 # your toolchain's version, 21 or later

      - uses: gradle/actions/setup-gradle@v6

      # Shows findings on the pull request's lines.
      - run: echo "::add-matcher::.github/sterling-problem-matcher.json"

      - run: ./gradlew build --continue

      - uses: actions/upload-artifact@v7
        if: failure()
        with:
          name: reports
          path: |
            **/build/reports/
            **/build/sterling/findings.json
```

Before the first run, copy
[`sterling-problem-matcher.json`](sterling-problem-matcher.json) to `.github/`
in your repository. To stop a pull request from merging when the gate fails,
make the `build` job a required status check on `main`.

- **`--continue`** reports more in one run. Without it, Gradle stops at the
  first failure, so a formatting error can hide a coverage shortfall. A compile
  error still stops SpotBugs and the tests in its module.
- **The problem matcher** turns compiler, SpotBugs, and coverage lines into
  annotations. GitHub shows only the first few from each step, so the log and
  the reports have the full list. See [Reading Sterling's
  output](tools.md#reading-sterlings-output).
- **The uploaded reports** include each module's [findings
  file](tools.md#the-findings-file), for scripts and coding agents.
- **The action versions** are major tags, to keep the example short. Pin each one
  to a commit SHA if your security policy asks for it.

## Checking only what a pull request changes

If existing code has findings or doesn't meet the coverage thresholds, check only
the lines that the pull request changes. Replace the workflow's build step with
this:

```yaml
- run: ./gradlew build --continue -Psterling.newCodeFrom=origin/main
```

That covers Error Prone, NullAway, SpotBugs, and coverage (see [Gate only new
code](adopting.md#gate-only-new-code)). For coverage alone, pass
`-Psterling.coverage.newCodeFrom=origin/main`. Neither property has an effect on
a tool whose `newCodeFrom` is set in a build script. To
check the formatting of changed files only, set
[`format.ratchetFrom`](adopting.md#ratchet) in the build script, because it has
no property.

Both compare with the point where the branch left `main`, so they need `main`
and its history. That's what `fetch-depth: 0` is for. Without it, the checkout
has one commit, and the build
[fails](troubleshooting.md#newcodefrom-names-a-reference-git-cant-find) instead
of skipping the check.

GitHub can show a compile finding on new code twice: as javac's warning, then as
the error that `stlLintNewCode` prints.

> [!NOTE]
> A push to `main` has no changed lines compared with `origin/main`, so the
> new-code checks always pass there. To stop the overall coverage figure from
> falling, set a [floor](coverage.md#a-floor-for-the-whole-project).

A change can cause a finding on a line it didn't touch, which these checks don't
fail on. To see those, run the whole gate on a schedule, in a workflow of its own
with an `on: schedule` trigger and no property:

```yaml
- run: ./gradlew stlCheck --continue
```

It fails until the old findings are fixed, so don't make it a required check. If
the reference is in `gradle.properties` or a build script, this run uses it too,
so pass it only in the pull request workflow.

## A stricter profile in CI

To use `STRICT` in CI and a more relaxed profile on developers' machines, pass
the profile in the build step:

```yaml
- run: ./gradlew build --continue -Psterling.profile=strict
```

A `profile` set in a build script overrides the property, so keep the default in
`gradle.properties` instead. See [Choosing the profile without editing the build
script](configuration.md#choosing-the-profile-without-editing-the-build-script).

A pull request can then fail in CI after passing locally. Developers can run the
same command before they push.

## Other CI systems

The same `./gradlew build --continue` works anywhere, if the job has:

- **JDK 21 or later to run Gradle**, even if you ship Java 17 bytecode. To use
  the same JDK on every machine, commit the file that [`updateDaemonJvm`
  writes](troubleshooting.md#the-gradle-daemon-runs-on-a-jdk-below-21).
- **Access to Maven Central and the Gradle Plugin Portal**, or a mirror of them.
- **The base branch and its history**, if you use `newCodeFrom` or
  `ratchetFrom`. Many systems clone only recent commits of one branch.
- **Whatever your tests need**, such as Docker for Testcontainers. The gate runs
  every `Test` task.

SpotBugs and coverage findings print one per line in [a fixed
format](tools.md#reading-sterlings-output), and compiler findings print in
javac's. A system that can match log lines can annotate both. For anything else,
read the [findings file](tools.md#the-findings-file).
