# Contributing to Sterling

Sterling is written in Java, and its build scripts use the Gradle Kotlin DSL.
You need JDK 21 to build it. The functional tests also need JDK 17, to check the
"needs Java 21" errors, and JDK 25, which they test as a consumer toolchain.
Gradle finds installed JDKs, including SDKMAN's, but doesn't download any.

```bash
./gradlew build                 # compile, unit tests and their coverage of the pure core,
                                # Javadoc, plugin validation, and stlCheck: the last
                                # Sterling release gating this code
./gradlew functionalTest        # tests that run real builds with TestKit
./gradlew spotlessApply         # format Sterling's own code
```

Functional tests run consumer builds on Gradle 9.0.0 and the latest Gradle, with
Java 21 and 25 toolchains. CI runs all four combinations on a pull request that
changes the plugin, its functional tests, or its versions or build scripts, so
you don't need to. A change to the agent plugin's scripts runs their tests on
both Gradle versions, with Java 21.

Before you open one, run the test classes that cover your change. They run on the
latest Gradle with Java 21 unless you choose another combination:

```bash
./gradlew functionalTest --tests '*CoverageTest'
./gradlew functionalTest --tests '*CoverageTest' -Psterling.test.gradle=9.0.0 -Psterling.test.java=25
```

A change to docs, unit tests, or CI workflows needs only `build`.

TestKit builds use a separate Gradle home, `~/.gradle/testkit`, which CI caches.
It holds a dependency cache for each Gradle version, so delete it if you need
the space.

## Mutation testing

PITest mutates the pure core (the logic the unit tests call, not the task glue)
and reports which mutants the unit tests don't kill. It takes about a minute, so
it isn't part of `build`; the `Mutation testing` workflow runs it nightly and
on demand (`gh workflow run mutation.yml --ref <branch>`), with the report as an
artifact. Run it locally with:

```bash
./gradlew :sterling-gradle-plugin:pitest   # report: sterling-gradle-plugin/build/reports/pitest
```

The build fails below the threshold in `sterling-gradle-plugin/build.gradle.kts`.
Raise it when a change kills more mutants. The mutants left are ones a unit test
can't see: log lines, hardening the JDK enforces twice over, and defaults that
the code sets again.

## Fuzzing

[Jazzer](https://github.com/CodeIntelligenceTesting/jazzer) looks for input that
one of these gets wrong: `ChangedLines`, which decides what counts as new code,
and `JavacDiagnostic`, which reads the compiler's output. `build` only replays the inputs in `src/fuzzTest/resources`. The `Fuzzing` workflow looks for
new ones nightly and on demand (`gh workflow run fuzz.yml --ref <branch>`). To
look for some locally, name one test class, because Jazzer fuzzes one per run:

```bash
./gradlew :sterling-gradle-plugin:fuzzTest --tests '*JavacDiagnosticFuzzTest' -Psterling.fuzz=5m
```

An input that fails is written to `sterling-gradle-plugin/build/fuzz/crash-*`, and
the workflow keeps it as an artifact. Once it's fixed, copy it beside the other
inputs, under a name that says what it is.

## Docs site

The guide in `docs/` is published at <https://balakmran.github.io/sterling/>.
[Zensical](https://zensical.org) builds it from `zensical.toml`. You need
[uv](https://docs.astral.sh/uv/) for this, not Gradle. `pyproject.toml` and
`uv.lock` pin Zensical, and `.python-version` pins Python 3.14, which uv
installs if it's missing. To preview the site, or build it the way CI does:

```bash
uv run --locked zensical serve                  # live preview at http://localhost:8000
uv run --locked zensical build --clean --strict # what CI runs: fails on a broken link or anchor
```

The site shows the latest release, not `main`, because the `Docs` workflow
deploys it when a release is published. To publish it again by hand, run
`gh workflow run docs.yml --ref main`, or add `-f ref=<tag>` to publish a
release's docs. Pull requests that change `docs/`, `zensical.toml`, or the uv
files build the site in strict mode.

## Pull requests

`main` takes changes only through pull requests. Create a branch from it, use
[Conventional Commits](https://www.conventionalcommits.org) (`feat:`, `fix:`,
`docs:`, and so on), and open a pull request. It's rebase-merged once CI passes.
release-please uses the commit messages to set the version and write the
changelog.

CI runs only the jobs that a pull request's files can affect. A change to the
guide or a unit test runs the build, which checks the docs against the code, but
no functional tests. Windows runs only on `main`, after the merge, when the
plugin or its build changed. To run everything on a branch first, including
Windows, use `gh workflow run ci.yml --ref <branch>`.

A change under `.github/` is also scanned by [zizmor](https://docs.zizmor.sh),
which looks for security mistakes in the workflows. Any finding fails the job. To
run it locally, use `uvx zizmor .github`. CodeQL scans the Java code and the
workflows through GitHub's default setup, so it has no workflow file here.

Most Dependabot bumps merge automatically once CI passes. Build-only ones, which
are the Gradle wrapper and the `build-tools` group, merge as `build(deps):`, so
they don't cause a release. These bumps wait for a person:

- **Error Prone, NullAway, SpotBugs, google-java-format, and JaCoCo:** they can
  fail builds with no code changes, so they're labeled `changes-findings`.
  Reword the commit to `feat(deps):` and describe what may newly fail.
- **Spotless:** set `jgit` in `gradle/libs.versions.toml` to the version the new
  `spotless-lib` depends on, in the same pull request.
- **Major versions** of anything, including GitHub Actions. Squash-merge a
  build-only one with a `build(deps):` title.
- **The docs site's Python packages,** because the docs job isn't a required
  check.

Release PRs never merge automatically. A release PR waits for the
[release checklist](#releasing).

If you bump a tool in the [Compatibility](docs/compatibility.md) table, add a
row above the newest one for the release it will ship in. Put the new version in
bold, and link to that release's section of [Upgrading](docs/upgrading.md) if it
has one. The unit tests check the bold and the link.

A change to the plugin's behavior needs a functional test. A new or changed
setting needs a line in the [settings
reference](docs/configuration.md#settings-reference), which the unit tests
check.

## Releasing

The release workflow runs only when you start it. That way, release-please
doesn't rebuild its PR, and CI doesn't run on it, after every change that lands
on `main`. When the changes you want are on `main`:

1. Run `gh workflow run release.yml --ref main`. It opens the release PR, or
   updates it, once. Add the "Can change findings" section to the PR's
   `CHANGELOG.md` and body last, just before you merge, because the next run
   rebuilds both.
2. Wait for the functional tests in the release PR's CI to pass. They cover all
   four combinations. `Build` can fail until step 4's changes are pushed.
3. Check out the release PR's branch, and run the latest JDK and the next Gradle
   once:
   `./gradlew functionalTest -Psterling.test.java=27` (with JDK 27 installed
   where Gradle detects it, such as SDKMAN!), then
   `-Psterling.test.gradle=<newest release candidate or nightly>`. Report any
   failure in the release PR. It blocks the release only if it's a regression in
   a supported cell.
4. Dogfood `../blade-svc-java-webmvc` as `CLAUDE.md` describes, and run the
   agent plugin's evals if the release changes a skill (`agent-plugins/evals/README.md`
   says how, and `--trials 3` shows flaky checks). If the release changes the
   plugin, also have Claude Code's `release-qa` agent
   (`.claude/agents/release-qa.md`) try it on a project Sterling hasn't been
   tried on, and settle each problem it reports. Then update what
   release-please can't. It bumps every version marked `x-release-please`, but a
   code block can't have the marker:
    - Set the version on the first line of the `stlInfo` samples in
      `docs/tasks.md` and `docs/tour.md`, and in the `"sterling"` key of the
      JSON samples in `docs/configuration.md` and `docs/tools.md`.
    - Update the output in `docs/tour.md` where the release changed it.
    - Extend the newest row of `docs/compatibility.md` to the release. A release
      that moved a pin already has a row, from the bump.
    - Move the `previous-sterling` eval fixture to the release before this one.
5. Once CI passes on what you pushed, merge the release PR and wait for CI to
   pass on `main`, which is the only run that tests Windows. Then run `gh workflow run release.yml --ref main` again.
   That run tags and creates the release, and its `publish` job uploads to the
   Plugin Portal and attests the build provenance of the jars. Check that the
   `attach-assets` job added the three jars and the `.intoto.jsonl` file to the
   GitHub release. Then merge the marketplace PR it opens.
6. Check that the `Docs` run for the release passed and that the site shows the
   new version. If it didn't run, start it as described under [Docs
   site](#docs-site).
7. Once the Plugin Portal serves the new version, bump `sterling` in
   `gradle/libs.versions.toml` in a `build:` pull request. That's the release
   that checks Sterling's build. Dependabot ignores it, because a `fix(deps):`
   bump would create another release.
