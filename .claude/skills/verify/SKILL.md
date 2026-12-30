---
name: verify
description: Run Sterling's required checks before calling a change done - the build, the functional tests that cover the change, the strict docs build, the workflow scan, and the dogfood service for plugin changes - and summarise what failed. Use after changing plugin code, tests, build scripts, docs or CI, or when asked to verify.
---

# Verify a Sterling change

Functional tests cover four cells: Gradle 9.0.0 and the latest, with Java 21
and 25 consumer toolchains. The pull request's CI runs all four, so locally run
only the test classes that cover the change, in one cell. CLAUDE.md
("Commands") says which changes need them.

This is the check at the end. While you edit, use the quick loop in CLAUDE.md
("Commands"), so a compile error or a broken unit test shows in seconds and not
here.

## Steps

1. Decide from the diff against `main` (`git diff --name-only main...HEAD`
   plus uncommitted changes) whether functional tests are needed. They are
   when any file is under `sterling-gradle-plugin/src/main`,
   `src/errorProneLoader`, `src/functionalTest` or `src/sharedTest`, is
   `gradle/libs.versions.toml`, the wrapper, a settings or build script
   (unless the change only configures the unit `test` task), or is under
   `agent-plugins/sterling/skills/*/scripts/`. Docs, unit tests, CI workflows
   and skill text don't need them. Then pick the classes: the ones the diff
   changes, and the ones that exercise the changed code or tool. For the
   scripts, use `-Psterling.test.tag=scripts` instead of `--tests`. For a
   version or build change, pick the changed tool's class and
   `CompatibilityTest`. Say which you picked and why.

2. Run, in the background:

   ```bash
   ./gradlew build functionalTest --tests '*<Class>' --warning-mode=fail
   ```

   with one `--tests` per class, or `./gradlew build --warning-mode=fail` when
   step 1 found none are needed. It uses the latest Gradle with Java 21. If the
   change depends on the Gradle or Java version, run the cell it matters in too
   (`-Psterling.test.gradle=9.0.0`, `-Psterling.test.java=25`). If it fails at
   `build` (compile, Javadoc, `validatePlugins`, `stlCheck`, formatting),
   report that: fix first. If a unit test class takes more than about 10
   seconds (`time` in `sterling-gradle-plugin/build/test-results/test/*.xml`),
   report it even when it passes, and look for the cause in the code it tests
   before calling the test slow.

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
   - Failed tests: read
     `sterling-gradle-plugin/build/test-results/functionalTest/*.xml` (or
     `.../test/*.xml`) for the test name and the assertion message. For a cell
     that failed in CI, rerun its class locally with that cell's flags.
   - A functional test that fails on Gradle output usually names an
     unexpected deprecation. Compare it with `Fixture.KNOWN_DEPRECATIONS`;
     only a third-party plugin's deprecation belongs there.
   - A download timeout (a Gradle distribution, Maven Central) is
     infrastructure: rerun once before treating it as a failure.

5. If the change touches plugin behaviour (anything under
   `sterling-gradle-plugin/src/main` or `src/errorProneLoader`), run the
   dogfood step from CLAUDE.md ("Dogfooding after a plugin change") in
   `../blade-svc-java-webmvc`, with `--include-build ../sterling`. Skip it when the earlier commands failed.

6. Report in a short table: the build, the functional test classes and their
   cell, and step 3's checks, pass or fail, or skipped with the reason from step
   1 or 3, and per failure the test (class and method), the cause in one line,
   and the file to look at. Say plainly when everything passed; don't hedge. When
   step 1 needed functional tests, add that the functional tests still have to
   pass in the pull request's CI before the change is done.
