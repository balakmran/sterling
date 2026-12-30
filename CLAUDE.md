# Sterling

One code-quality gate for Java 21+ Gradle builds: google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions tested together, run by stlCheck and tuned by one profile.
Published as a Gradle plugin under `dev.balakmran.sterling`.

`ROADMAP.md` lists the milestones: which are released, how the next 0.x
minors are picked, what 1.0 waits for, and the plan each follows. Read it
before starting work, and do not build anything on its "Later" list until the
user picks it for a minor. Each milestone's plan in `docs/plans/`
records what that release decided; the agent plugin has its own,
`docs/plans/agent-plugin.md`.

## Identifiers

| Thing | Value |
|---|---|
| Maven group | `dev.balakmran.sterling` |
| Plugin artifact | `sterling-gradle-plugin` |
| Plugin ID | `dev.balakmran.sterling` |
| Java package | `dev.balakmran.sterling` |
| Extension name | `sterling` |
| Task group | `sterling` |
| Task prefix | `stl` (e.g. `stlFmt`, `stlCheck`) |

These are frozen. Do not rename them.

## What Sterling ships

Five tools, each with an `enabled` flag whose default comes from `profile`:

| Tool | Gradle plugin applied | Sterling task |
|---|---|---|
| google-java-format | `com.diffplug.spotless` | `stlFmt`, `stlFmtCheck` |
| Error Prone | `net.ltgt.errorprone` | `stlLint` |
| NullAway | none; an Error Prone plugin in the `errorprone` configuration, plus JSpecify on `compileOnly` | `stlLint` |
| SpotBugs | `com.github.spotbugs-base` | `stlBugs` |
| JaCoCo | `jacoco` (core) | `stlCov` |

`stlCheck` aggregates the enabled verify tasks; `stlInfo` prints the resolved
configuration.

## Layout

```
sterling/
├── ROADMAP.md                       # milestones after the current one
├── settings.gradle.kts
├── gradle/libs.versions.toml        # every version lives here
├── sterling-gradle-plugin/
│   └── src/
│       ├── main/java/dev/balakmran/sterling/  # public API and the plugin
│       ├── main/java/.../sterling/internal/   # task types; not for consumers
│       ├── main/resources/          # SpotBugs exclude filter (versions.properties is generated)
│       ├── ruleTables/              # build only: writes the packed check and pattern tables
│       ├── errorProneLoader/        # javac plugin, packed as a jar inside the plugin's
│       ├── sharedTest/java/...      # helpers the unit and functional tests share
│       ├── test/java/...            # unit tests (ProjectBuilder)
│       ├── fuzzTest/                # Jazzer fuzz tests and the inputs `build` replays
│       └── functionalTest/java/...  # TestKit tests (the important ones)
├── README.md                        # landing page: tool table, install, first run; links into docs/
├── CONTRIBUTING.md                  # building and testing Sterling
├── zensical.toml                    # docs site config (nav, exclude_docs, validation)
├── pyproject.toml, uv.lock          # the docs site's Python tooling; .python-version pins 3.14
├── docs/                            # the guide, published as the site; plans/ is not
│   ├── sterling-trial.init.gradle   # tries Sterling on a build without it; TrialTest runs it
│   └── plans/
├── agent-plugins/
│   ├── sterling/                    # the agent plugin: manifests per agent, skills/
│   ├── evals/                       # fixtures and the Java eval harness (harness/) that runs the skills
│   └── schemas/                     # Agent Plugins schema, vendored for CI
└── .github/workflows/
```

The agent plugin's version is always Sterling's: release-please bumps its three
manifests and each skill's `metadata.sterling-version`, and `AgentPluginTest`
fails if they differ from `version.txt`. Its plan is
`docs/plans/agent-plugin.md`. A new skill's `SKILL.md` must be added to
`extra-files` in `release-please-config.json`.

The plugin's description in `sterling-gradle-plugin/build.gradle.kts`
(`pluginDescription`) is the tagline under the title of `README.md`,
`docs/index.md` and this file, and the summary of `package-info.java`;
`TaglineTest` fails if they differ. Settings and pinned versions are
documented in `docs/`, which `DocsTest` checks against the code. `docs/` is
published at <https://balakmran.github.io/sterling/> on each release.

`sterling-rules` (Checkstyle config) arrives with Checkstyle, on the "Later"
list in `ROADMAP.md`. Do not create it until Checkstyle is picked for a minor.

## Commands

```bash
./gradlew build                          # compile, unit tests, their coverage, validatePlugins, stlCheck
./gradlew functionalTest                 # TestKit tests in one cell, picked by -P flags
./gradlew spotlessApply                  # format this repo's Java and build scripts
./gradlew publishPlugins --validate-only # publishing dry run
uv run --locked zensical build --strict  # the docs site, as CI builds it; needs uv, not Gradle
```

While you work, after each edit to the plugin's Java, run only the lint and the
unit test classes that cover it, which takes seconds:

```bash
./gradlew :sterling-gradle-plugin:stlLint :sterling-gradle-plugin:test --tests '*<Class>Test' -q
```

Run `./gradlew build` before declaring any change done. When the change can
alter what a TestKit build does, also run the functional test classes that
cover it, in one cell (`./gradlew functionalTest --tests '*CoverageTest'`):

- plugin code, resources or functional tests (`sterling-gradle-plugin/src/main`,
  `src/errorProneLoader`, `src/functionalTest`, `src/sharedTest`);
- versions or the build itself (`gradle/libs.versions.toml`, the wrapper,
  settings or build scripts), except a change confined to the unit `test` task;
- the agent plugin's scripts (`agent-plugins/sterling/skills/*/scripts/`),
  which the tests tagged `scripts` run (`ScriptTest` and its subclasses).

Don't run the full matrix locally: the pull request's CI runs all four cells
(for the scripts, both Gradle versions), and such a change is done only once
they pass. Docs, unit
tests, CI workflows and skill text need only `build`.

## Dogfooding after a plugin change

After any change to the plugin's behaviour, run it in the dogfood service,
`../blade-svc-java-webmvc` (a Spring Boot 4 service on Java 25 with Lombok),
before calling the change done. `--include-build ../sterling` swaps in this
checkout for the version the service pins, so nothing is published and
`mavenLocal()` never shadows a released version:

```bash
./gradlew --include-build ../sterling stlInfo
./gradlew --include-build ../sterling build
./gradlew --include-build ../sterling build -Psterling.profile=strict
```

Check that `stlInfo` shows the change and that both builds pass, or that a new
failure is one the change intends. Exercise the change itself too (a setting
it adds, a flag it turns off). Don't edit the service to make a build pass;
report what failed. Docs-only and CI-only changes skip this.

## Plugin authoring rules

These are non-negotiable. Most Gradle plugin bugs come from breaking one of them.

1. **Configuration cache safe.** Never capture `Project`, `Task` or the extension
   inside a task action or a lambda that runs at execution time. Task inputs are
   `Property`/`Provider` values wired at configuration time.
2. **Lazy everything.** `tasks.register` and `tasks.named`, never `tasks.create`
   or `tasks.getByName`. No `afterEvaluate`.
3. **Conventions, not values.** Extension defaults use `.convention(...)` so a
   consumer's explicit `set(...)` always wins. Profile-derived defaults use
   `profile.map { ... }`.
4. **Flags never decide plugin application.** The consumer's `sterling { }`
   block runs after Sterling is applied. Always apply the underlying plugins;
   honour each `enabled` flag lazily: `dependsOn`/`finalizedBy` through
   `Flags.whenOn` (never `flag.map`, whose tasks Gradle can drop), `onlyIf` on a
   `Provider<Boolean>`, `errorprone.isEnabled` bound to a provider, plain (non-`Property`)
   tool values such as the JaCoCo agent's `enabled` set in a `taskGraph.whenReady`
   listener (a configuration action can run before `sterling { }`) that asks
   `graph.hasTask(...)` about this project's own tasks and never walks
   `graph.getAllTasks()`, which reads other projects' tasks under Isolated
   Projects, and
   tool dependencies added inside `withDependencies { }` so nothing resolves
   when a tool is off.
5. **React, don't apply.** The plugin reacts with
   `pluginManager.withPlugin("java") { ... }`. It never applies `java` itself.
6. **Wrap tool tasks, don't replace them.** `stl*` tasks are aggregates that
   `dependsOn` the underlying tool tasks. The tools' own task names keep working.
   Exception: use `com.github.spotbugs-base`, not `com.github.spotbugs`, and
   register `spotbugsMain` in Sterling so SpotBugs never attaches itself to
   `check`; and replace `spotbugsMain` / `stlBugsBaselineScan`'s execution
   action via `WarmSpotbugs` to reuse Gradle worker JVMs across modules
   (keeping the `SpotBugsTask` type and falling back to `SpotBugsTask.run()`
   when custom plugins, `extraArgs` or a heap flag other than `-Xmx` are set).
7. **Sterling owns `check`.** Tools must not attach themselves to `check`
   (Spotless `enforceCheck = false`, SpotBugs base plugin). Only `stlCheck` is
   wired to `check`, and only when `attachToCheck` (default from the profile)
   says so.
8. **Change or verify, never both.** A task either modifies sources (`stlFmt`)
   or verifies them. Never one task that does both.
9. **Every task has a one-line `description`.** The `stl*` tasks a user
   runs use `group = "sterling"`, so that group lists only them; internal
   helpers such as `stlFindings` or `stlToolchainCheck` have no group. A
   tool's task that Sterling registers keeps the tool's own group:
   `spotbugsMain` is in `verification`, as the full SpotBugs plugin puts it.
10. **Strict validation passes.** `validatePlugins` runs with
    `enableStricterValidation = true`; annotate every task property.

## Compatibility targets

- **Consumers:** Java 21+ project toolchain, Gradle 9.0+, and the Gradle
  daemon on JDK 21+ (google-java-format runs inside it). Sterling fails fast
  with a clear message on a toolchain below 21 (`stlToolchainCheck`) and, at
  apply time, on a daemon JVM below 21. Java 17 is not supported.
- **Plugin bytecode:** JVM 17, so Sterling still loads on a JDK 17 daemon and
  can print that message instead of an `UnsupportedClassVersionError`. Don't
  raise it, and don't add Java 17 support on the strength of it.
  Build Sterling itself with a JDK 21 toolchain.
- **Languages:** the plugin and its tests are Java, compiled with
  `--release 17`, so Java 17 language features only. Build scripts are Gradle
  Kotlin DSL. No Kotlin source code.
- Functional tests run against Gradle 9.0.0 and the latest stable Gradle, with
  consumer toolchains 21 and 25. A pull request's CI runs all four cells, in
  shards; `main` runs only 9.0.0 × 25, on Linux and Windows, because the pull
  request already tested the same code. `IsolatedProjectsTest` runs only in the
  latest Gradle's cells. Locally, `functionalTest` runs one cell, picked with
  `-Psterling.test.gradle=9.0.0` and `-Psterling.test.java=25` (default:
  latest × 21).

When pinning a version (Gradle, Spotless, google-java-format, Error Prone,
NullAway, JSpecify, SpotBugs, JaCoCo), check the current stable release rather
than relying on memory or the plan, and record it in `gradle/libs.versions.toml`.
If a version in the plan doesn't exist, use the latest available and update the plan.

## Testing

- Functional tests build throwaway projects in a JUnit `@TempDir` and run them
  with `GradleRunner`. They are the source of truth for behaviour.
- Every case in the plan's test table has a functional test.
- Every `enabled` flag has a test that turns it off and asserts the tool did
  not run (and, for dependency-backed tools, that its artifact wasn't resolved).
- Deprecations: functional tests run with `--warning-mode=all` and fail on any
  Gradle deprecation except those in `Fixture.KNOWN_DEPRECATIONS`, each a
  third-party plugin's, to be removed when that plugin fixes it.
- Configuration cache: tests run with `--configuration-cache` and
  `--configuration-cache-problems=fail`, and at least one test asserts the cache
  is reused on a second run.
- Assert on task outcomes (`TaskOutcome.SUCCESS`, `FAILED`, `UP_TO_DATE`,
  `SKIPPED`), not just on log text.

## Conventions

- Conventional Commits (`feat:`, `fix:`, `test:`, `build:`, `docs:`, `ci:`,
  and `chore:` for tooling that isn't the build).
  release-please derives versions and the changelog from them.
- One logical change per commit, following the work breakdown in the plan.
- Trunk-based: never commit to `main`. Branch from it as `feat/`, `fix/`,
  `ci/`, `docs/`, `build/`, `test/` or `chore/` plus a short name, open a PR, and
  rebase-merge once CI passes, so commit messages reach `main` unchanged. `/ship`
  does this, and lets `docs`, `test`, `ci` and `chore` PRs merge themselves
  (its step 9 has the exceptions); a person merges the rest. CI
  runs on PRs and on pushes to `main`, only the jobs the diff can affect; a
  push to `main` is compared with the last commit that passed there. Windows
  runs on `main` only, never on PRs. Pushes to `main` also warm the shared
  Gradle and TestKit caches. A new file that a job reads goes in `ci.yml`'s
  "Classify changed files" step. A change under `.github/` is scanned by zizmor
  (`uvx zizmor .github`), and any finding fails the job. CodeQL runs through
  GitHub's default setup, so it has no workflow file. `scorecard.yml` also runs
  on pushes to `main` and weekly. release-please opens its PRs with a GitHub App
  token, so their CI runs like any other.
- Dependency bumps: Dependabot commits Gradle bumps as `fix(deps):` and
  auto-merges them once CI passes; the wrapper and `build-tools` merge as
  `build(deps):`. Major versions, Spotless (JGit moves with it, by hand) and uv
  bumps wait for a person. So do Error Prone, NullAway, SpotBugs,
  google-java-format and JaCoCo, labelled `changes-findings`: reword those to
  `feat(deps):` with a note on what may newly fail (`ROADMAP.md` rule 7). No
  release PR merges itself: run the release checklist in `CONTRIBUTING.md`,
  then merge by hand.
- Sterling's own code is gated by the previous Sterling release (`sterling` in
  `gradle/libs.versions.toml`, bumped by hand after each release): its Java is
  formatted with google-java-format and checked by Error Prone, NullAway and
  SpotBugs, with warnings as errors and coverage off. Every package is
  `@NullMarked`, so a new package's `package-info.java` needs it too, and a
  value that can be null is `@Nullable`. Build scripts are formatted with ktfmt
  through Spotless. javac also runs with `-Xlint:all`.
- Code comments (`//` and `/* */` inside method bodies, fields and build
  scripts) are concise and direct: one line, two at most. Say why, not what.
  This limit doesn't apply to Javadoc.
- Javadoc is as long as it needs to be, in Google Java Style: a summary
  fragment, then paragraphs (`<p>`) for defaults, behaviour and examples, then
  `@param`, `@return` and `@throws` as they apply. Every public class, method
  and enum constant has it, and so do package-private helpers worth explaining.
  Each package has a `package-info.java`. The `javadoc` task runs in `build`
  with `-Xdoclint:all -Xwerror`, so missing or broken public docs fail it.
- Code, test names and comments never cite the plan (its test or step numbers).
  The plan is temporary; name what's being tested instead.
- `gradle/libs.versions.toml` follows the rules in its header: grouped, sorted,
  and every alias named after its version key.
- No new dependency without a reason; every plugin dependency ends up on the
  consumer's buildscript classpath, so review each `implementation` line, and
  remove one the code no longer imports.
- Public API is the `dev.balakmran.sterling` package: the plugin, the
  extension, its settings classes and `Profile`, each with Javadoc. Anything
  else is package-private, or public in `dev.balakmran.sterling.internal` when
  Gradle needs it (task types).
