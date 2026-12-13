# Contributing to Sterling

Sterling is written in Java; its build scripts use the Gradle Kotlin DSL.
Building it needs JDK 21; its functional tests also need JDK 17, to check the
"needs Java 21" errors, and JDK 25, a consumer toolchain they test. Gradle
finds installed JDKs, including SDKMAN's, and doesn't download any.

```bash
./gradlew build                 # compile, unit tests, Javadoc, plugin validation,
                                # and stlCheck: the last Sterling release gating this code
./gradlew functionalTestLocal   # tests that run real builds with TestKit
./gradlew spotlessApply         # format Sterling's own code
```

Functional tests run consumer builds on Gradle 9.0.0 and the latest Gradle,
with Java 21 and 25 toolchains. CI runs Gradle 9.0.0 with Java 25, and
`functionalTestLocal` runs the other three combinations, one after another to
save memory; add `--continue` to run the rest after one fails. Run it before
opening a pull request that changes the plugin, its functional tests, its
versions or build scripts, or the agent plugin's scripts; a change to docs,
unit tests or CI workflows needs only `build`. To run one combination, CI's
for example:

```bash
./gradlew functionalTest -Psterling.test.gradle=9.0.0 -Psterling.test.java=25
```

TestKit's builds use their own Gradle home, `~/.gradle/testkit`, which CI
caches; it holds a dependency cache per Gradle version, so delete it to
reclaim space.

## Docs site

The guide in `docs/` is published at <https://balakmran.github.io/sterling/>,
built by [Zensical](https://zensical.org) from `zensical.toml`. It needs
[uv](https://docs.astral.sh/uv/), not Gradle: `pyproject.toml` and `uv.lock`
pin Zensical, and `.python-version` pins Python 3.14, which uv installs if
it's missing. CI runs the same commands. To preview it:

```bash
uv run --locked zensical serve                  # live preview at http://localhost:8000
uv run --locked zensical build --clean --strict # what CI runs: fails on a broken link or anchor
```

The site shows the latest release, not `main`: the `Docs` workflow deploys it
when a release is published. To republish by hand, run
`gh workflow run docs.yml --ref main`, or add `-f ref=<tag>` to publish a
release's docs. Pull requests that touch `docs/`, `zensical.toml` or the uv
files build the site in strict mode.

## Pull requests

`main` takes changes only through pull requests. Branch from it, commit with
[Conventional Commits](https://www.conventionalcommits.org) (`feat:`, `fix:`,
`docs:` and so on), and open a pull request; it's rebase-merged once CI
passes. CI runs only the jobs a pull request's files can affect: a change to
the guide or a unit test runs the build, which checks the docs against the
code, but no functional tests. Windows runs only on `main`, after the merge,
when the plugin or its build changed; to run everything on a branch first,
Windows included, use `gh workflow run ci.yml --ref <branch>`. The commit
messages drive the version and the changelog, through release-please.

Dependabot bumps that can't change findings merge themselves once CI passes.
No release does: CI runs one test cell, so a release PR waits for the
[release checklist](#releasing). A bump of Error Prone, NullAway, SpotBugs or google-java-format is labelled
`changes-findings` instead: reword its commit to `feat(deps):` and say what
may newly fail, because it can fail builds that changed nothing.

A bump of a tool in [Compatibility](docs/compatibility.md)'s table adds a
row above the newest one, for the release it will ship in, with the new
version in bold and a link to that release's section of
[Upgrading](docs/upgrading.md) if it has one. The unit tests check the bold
and the link.

A change to the plugin's behaviour needs a functional test, and a new or
changed setting needs its line in the
[settings reference](docs/configuration.md#settings-reference); the
unit tests check that.

## Releasing

The release workflow runs only when you start it, so release-please doesn't
rebuild its PR, and CI doesn't run on it, after every change that lands on
`main`. When the changes you want are on `main`:

1. Run `gh workflow run release.yml --ref main`. It opens the release PR, or
   brings it up to date, once. Add the "Can change findings" section to the
   PR's `CHANGELOG.md` and body last, just before merging: the next run
   rebuilds both.
2. CI ran one test cell on every change, so before merging, check out the
   release PR's branch and run `./gradlew build functionalTestLocal`, which runs
   the other three cells.
3. Run the latest JDK and the next Gradle once: `./gradlew functionalTest
   -Psterling.test.java=27` (with JDK 27 installed where Gradle detects it,
   such as SDKMAN!), then `-Psterling.test.gradle=<newest release candidate or
   nightly>`. A failure is reported in the release PR, and blocks
   the release only if it's a regression in a supported cell.
4. Dogfood `../blade-svc-java-webmvc` as `CLAUDE.md` describes, and run the
   agent plugin's evals if the release changes a skill. release-please bumps
   every version marked `x-release-please`, but a code block can't carry the
   marker: set the version on the first line of the `stlInfo` samples in
   `docs/tasks.md` and `docs/tour.md`, and in the `"sterling"` key of the
   JSON samples in `docs/configuration.md` and `docs/tools.md`. Update
   `docs/tour.md`'s output where the release changed it, extend the newest
   row of `docs/compatibility.md` to the release (a release that moved a pin
   has its own row already, from the bump), and move the `previous-sterling`
   eval fixture and `verify/upgrade.sh` to the release before this one.
5. Merge the release PR and wait for CI to pass on `main`, the only run that
   tests Windows. Then run `gh workflow run release.yml --ref main` again. That
   run tags the release and creates it, and the `publish` job
   uploads to the Plugin Portal and attests the jars' build provenance; then
   merge the marketplace PR it opens.
6. Check that the `Docs` run for the release passed and that the site shows
   the new version. If it didn't run, start it as described under
   [Docs site](#docs-site).
7. Once the Plugin Portal serves the new version, bump `sterling` in
   `gradle/libs.versions.toml`, the release that gates Sterling's own build,
   in a `build:` pull request. Dependabot ignores it: as a `fix(deps):` bump
   it would cut another release.
