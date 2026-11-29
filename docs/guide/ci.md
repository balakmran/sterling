# Sterling in CI

Run `./gradlew stlCheck` (or `build`, which runs it through `check`). A failure
says what's wrong on the console; this page turns those lines into annotations
on the pull request.

## Annotations from the console output

[`sterling-problem-matcher.json`](sterling-problem-matcher.json) is a GitHub
Actions [problem matcher](https://github.com/actions/toolkit/blob/main/docs/problem-matchers.md).
It annotates the files and lines in javac's diagnostics (Error Prone and
NullAway) and in Sterling's [console format](tools.md#reading-sterlings-output)
(SpotBugs and JaCoCo). It needs no code scanning, so it works on private
repositories.

Copy it into your repository, then register it before the build:

```yaml
- name: Register Sterling's problem matcher
  run: echo "::add-matcher::.github/sterling-problem-matcher.json"

- name: Check
  run: ./gradlew stlCheck
```

Findings appear as annotations on the changed lines of the pull request.
Sterling's own lines are all errors; javac's are errors or warnings as javac
reports them. Paths are relative to the root project, so the repository root
must be the Gradle root, as it is in a default checkout.

## SARIF for SpotBugs

Where code scanning is available, SpotBugs's SARIF report can go there instead,
which keeps findings in the Security tab. `spotbugsMain` writes it to
`build/reports/spotbugs/main.sarif` (`stlInfo --json` lists the path):

```yaml
- name: Check
  run: ./gradlew stlCheck

- name: Upload SpotBugs findings
  if: always()
  uses: github/codeql-action/upload-sarif@v4
  with:
    sarif_file: build/reports/spotbugs/main.sarif
```

`if: always()` uploads the report when the check fails, which is when it matters.
Pin the action to a commit, as for any third-party action.

In a multi-module build each module writes its own report. Run the check with
`--continue`, so every module's SpotBugs runs even after one fails, and upload
each report with its own `category`, which keeps one module's findings from
replacing another's:

```yaml
- name: Check
  run: ./gradlew stlCheck --continue

- name: Upload SpotBugs findings (billing)
  if: always()
  uses: github/codeql-action/upload-sarif@v4
  with:
    sarif_file: billing/build/reports/spotbugs/main.sarif
    category: spotbugs-billing
```

Repeat the upload step for each module.

## New-code coverage on pull requests

With a service below its coverage threshold overall, hold the pull request's own
lines to the threshold by naming the base branch. The checkout needs the history
back to where the branch left it, which `actions/checkout`'s default depth of one
commit doesn't have:

```yaml
- uses: actions/checkout@v7
  with:
    fetch-depth: 0

- name: Check
  run: >-
    ./gradlew stlCheck
    ${{ github.base_ref && format('-Psterling.coverage.newCodeFrom=origin/{0}', github.base_ref) || '' }}
```

`actions/checkout` builds a pull request on a merge commit of the pull request into
its base, with `origin/<base>` still at the base's tip. The merge base of the two is
that tip, so exactly what the pull request adds counts, and what the base gained
since the pull request branched doesn't. On a push there's no `github.base_ref`, so
the expression leaves the property out and the whole project is measured; a workflow
that runs only on pull requests can pass
`-Psterling.coverage.newCodeFrom=origin/${{ github.base_ref }}` directly.

A failure lists the uncovered lines in the format the
[problem matcher](#annotations-from-the-console-output) already reads, so each
appears as an annotation on the changed line.
