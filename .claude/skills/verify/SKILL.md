---
name: verify
description: Run Sterling's required checks before calling a change done - the build, the three functional-test cells CI skips (functionalTestLocal) when the change can affect them, the strict docs build, the workflow scan, and the dogfood service for plugin changes - and summarise what failed. Use after changing plugin code, tests, build scripts, docs or CI, or when asked to verify.
---

# Verify a Sterling change

Functional tests cover four cells: Gradle 9.0.0 and the latest, with Java 21
and 25 consumer toolchains. CI runs only 9.0.0 × 25; `functionalTestLocal`
runs the other three. CLAUDE.md ("Commands") says which changes need them.

## Steps

1. Decide from the diff against `main` (`git diff --name-only main...HEAD`
   plus uncommitted changes) whether `functionalTestLocal` is needed. It is
   when any file is under `sterling-gradle-plugin/src/main`,
   `src/errorProneLoader` or `src/functionalTest`, is
   `gradle/libs.versions.toml`, the wrapper, a settings or build script
   (unless the change only configures the unit `test` task), or is under
   `agent-plugins/sterling/skills/*/scripts/`. Docs,
   unit tests, CI workflows and skill text don't need it. A release PR always
   does. When unsure, it's needed. Say which files decided it.

2. Run, in the background (the three cells run one after another, in about 10
   minutes):

   ```bash
   ./gradlew build functionalTestLocal --warning-mode=fail
   ```

   or `./gradlew build --warning-mode=fail` when step 1 found it isn't
   needed. `functionalTestLocal` runs `functionalTestLatestJava21`,
   `functionalTestLatestJava25` and `functionalTestGradle90Java21`. If it
   fails at `build` (compile, Javadoc, `validatePlugins`, `stlCheck`,
   formatting), report that: fix first.

3. Run the checks `build` doesn't include, for the files in the diff. Neither
   uses Gradle, so they can run while step 2 does:
   - `docs/` (except `docs/plans/` and `docs/reviews/`), `zensical.toml`,
     `.python-version`, `pyproject.toml`, `uv.lock` or `ci.yml`: the site, as
     CI builds it. A broken link or anchor fails it.

     ```bash
     uv run --locked zensical build --clean --strict
     ```

   - `.github/`: the workflow scan. Any finding fails the job in CI.

     ```bash
     uvx zizmor .github
     ```

4. On failure, find the cause rather than quoting the log tail:
   - A failed cell stops the ones after it. Rerun with `--continue` to get
     results from all three.
   - Failed tests: read
     `sterling-gradle-plugin/build/test-results/<cell task>/*.xml` (or
     `.../test/*.xml`) for the test name and the assertion message, and say
     which cell failed.
   - A functional test that fails on Gradle output usually names an
     unexpected deprecation. Compare it with `Fixture.KNOWN_DEPRECATIONS`;
     only a third-party plugin's deprecation belongs there.
   - A download timeout (a Gradle distribution, Maven Central) is
     infrastructure: rerun once before treating it as a failure.

5. If the change touches plugin behaviour (anything under
   `sterling-gradle-plugin/src/main` or `src/errorProneLoader`), run the
   dogfood step from CLAUDE.md ("Dogfooding after a plugin change") in
   `../blade-svc-java-webmvc`, with `--include-build ../sterling`. Skip it when the earlier commands failed.

6. Report in a short table: each cell, the build and step 3's checks, pass or
   fail, or skipped with the reason from step 1 or 3, and per failure the test (class and
   method), the cause in one line, and the file to look at. Say plainly when everything passed; don't hedge. The fourth
   cell, 9.0.0 × 25, runs in CI on the pull request.
