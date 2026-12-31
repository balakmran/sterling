# Sterling roadmap

A living document: what Sterling is for, the rules every release follows, the
milestones released so far, how the next 0.x minors are picked, and what 1.0
waits for. Each milestone gets its own detailed plan in
[`docs/plans/`](docs/plans/) when work on it starts; the plan, not this page,
is the spec.

## What Sterling is

A tested, version-locked bundle of the modern Java quality stack for Gradle:
google-java-format, Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo.
One plugin, one profile, tool versions known to work together, and a fast
compile-time gate that people and coding agents run locally.

**Who it's for:** Gradle projects on Java 21+, with Spring Boot 4 services as
the primary audience. Spring Framework 7 and Boot 4 adopted JSpecify and check
themselves with NullAway, and Spring now recommends the same for applications.
Spring Boot 3.x is not a target: its open-source support ended in June 2026
and most 3.x services run on Java 17, below Sterling's floor.

**Not for:** Maven builds, Android projects, modules with Kotlin or Groovy
sources, Java 17 toolchains.

**What it replaces:** a hand-written `build-logic`, or the NullAway snippet
copied from Spring's demo project. Spring's own `io.spring.nullability` plugin
sets up Error Prone and NullAway only, so null checking alone isn't the reason
to pick Sterling: the tested bundle and the single gate are. Sterling sits
beside SonarQube, as the local gate that runs before the pull request.

## Rules every milestone follows

1. **Depth before breadth.** Each tool Sterling adds is another version to bump
   and test every month. Making the current tools easy to adopt comes before
   adding new ones.
2. **Lower the adoption wall.** Most teams give up on quality tooling at the
   first wall of findings or the reformat diff. Each milestone should make that
   wall lower.
3. **Wrap, don't reinvent.** Where a healthy plugin or upstream feature exists
   (Spotless ratchet, Error Prone patching, OpenRewrite, CycloneDX,
   dependency-analysis), Sterling exposes it or documents it instead of
   building its own.
4. **New checks start opt-in.** A new tool or rule set is off in `STANDARD`
   until dogfooding shows it's quiet enough to turn on.
5. **The gate stays deterministic.** Nothing in `stlCheck` depends on the
   network, the clock or state the build writes back to the repository. A git
   ref the project names (`ratchetFrom`, the new-code base) is allowed.
6. **One plugin ID per kind of target.** Framework support (Spring, later
   others) reacts to that framework's plugin inside the existing plugin; a new
   ID is added only when its behaviour would be wrong elsewhere.
7. **A bump that can change findings is a minor release.** A new Error Prone
   adds checks and a new google-java-format reformats code, so either can fail
   a build that changed nothing. Those go out as a minor release with a note
   on what changed; only bumps that change no findings are patches.
8. **Every release passes the full matrix.** CI runs all four cells on
   every pull request that can change a consumer's build, the release PR
   included. No release merges itself. A bump of a tool that reaches
   consumers, on their buildscript classpath or in their compilations, waits
   out a cooldown before it merges.

## Milestones

### v0.1.0 — First stable release

Released 2026-11-14.

Ship the five tools behind one profile, resolvable from the Plugin Portal.
Scope and acceptance criteria: [`docs/plans/v0.1.0.md`](docs/plans/v0.1.0.md).

Changes agreed before GA:

- **One plugin ID.** `dev.balakmran.sterling` sets up the tools whenever the
  `java` plugin is applied, so there is no separate plugin to choose.
- **`JSpecifyMode` on in `STRICT` only,** behind a new `nullAway.jspecifyMode`
  setting. Spring calls the mode "still under development" and recommends it
  as a second step; it's where most false positives on generic and lambda code
  come from.
- **Dogfood checks:** a Lombok module (`@Data`, `@Builder`) compiles cleanly
  under Error Prone and NullAway and doesn't drag coverage down.
- **Existing tool plugins:** a functional test and a docs note for a project
  that already applies Spotless or SpotBugs at another plugin version, the
  first thing a brownfield build hits.
- **Release policy** for tool bumps (rule 7), stated in the docs.

### v0.2.0 — Adopt it on a real Spring Boot 4 service

Released 2026-11-15.

Remove the reasons a Spring team backs out in the first hour.

- Spring-aware NullAway defaults: `CheckContracts` and
  `HandleTestAssertionLibraries` on every compilation, and guidance on
  NullAway's known limits with Spring. `CustomContractAnnotations` is dropped:
  NullAway honours any annotation named `Contract`.
- Spring Boot behaviour, such as leaving the application class out of
  coverage, switched on by reacting to `org.springframework.boot`.
- Lombok: a functional test and a README section.
- `format.style`: `GOOGLE` (default) or `AOSP`, the same engine with 4-space
  indentation, so existing code needs a far smaller reformat.
- `format.ratchetFrom`, exposing Spotless's ratchet for brownfield projects.
  It reads git through JGit, so it must pass the configuration cache tests.
- Coverage: leave out classes compiled from generated sources; count extra
  `Test` tasks and JVM test suites such as `integrationTest`.
- Supported overrides of tool versions, so a project can take an Error Prone
  or NullAway release before Sterling ships one.
- When `stlSec` or `stlCov` fails, print the findings or the shortfall to the
  console, so neither a person nor a coding agent has to open an HTML report.
- Multi-module recipe: a convention plugin in `build-logic`, documented and
  covered by a functional test. Aggregation was planned for 0.5.0, later
  dropped (see the decisions log).
- An example Spring Boot 4 service in a public repository. It is the "done
  when" below, and the public proof that closed-source adopters can't give.
- Migration page: from Spring's NullAway snippet, and from a hand-written
  `build-logic`.
- Releases: a Dependabot bump that passes the matrix and changes no findings
  becomes a patch release with no manual steps (rule 7 covers the rest).
- An agent plugin for GitHub Copilot (CLI and VS Code), Claude Code and
  Codex, installed at user scope from the `balakmran/agent-plugins`
  marketplace: skills to adopt Sterling, fix its findings, upgrade it and
  write code that passes it, plus `stlInfo --json` for them to read. Its
  version is Sterling's. Plan:
  [`docs/plans/agent-plugin.md`](docs/plans/agent-plugin.md).

**Done when** a Spring Boot 4 service with Lombok, generated OpenAPI code and an
integration test suite adopts Sterling with nothing in its build but the
plugin, a profile and a coverage exclude or two.

Planned alongside 0.2.0 and not built then; each is now in its milestone:

- 0.3.0: `SECURITY.md`, the "what Sterling does in plain Gradle" page (so
  leaving looks cheap), a compatibility table per release, a local run on the
  latest JDK and the next Gradle before each release, and an IDE setup page.
- 0.4.0: a Windows cell and the OpenSSF Scorecard badge.
- Before 1.0: the documentation site (Zensical on GitHub Pages), first
  planned for 0.5.0.

### v0.3.0 — A green build on day one, and one-command fixes

Released 2026-11-27.

Scope and acceptance criteria: [`docs/plans/v0.3.0.md`](docs/plans/v0.3.0.md).

- `LENIENT` reports Error Prone's error-level findings as warnings, so adding
  Sterling never fails a build that compiled before.
- SpotBugs's own baseline support, exposed for brownfield projects.
- Formatting is google-java-format alone, as the Google Java Style Guide
  defines it. Sterling stops adding Spotless's `formatAnnotations()` by
  default: the step picks type-use annotations from a list of simple names,
  not from `@Target` as the guide does (§4.8.5.1), and joins stacked
  annotations such as `@NotBlank @Size(...)` past the 100-column limit
  (§4.4), which `stlFmtCheck` then accepts. `format.formatAnnotations = true`
  brings the step back. Placing type-use annotations right before the type is
  left to Error Prone's `AnnotationPosition`, which reads `@Target`: opt-in
  (rule 4), and a patch `stlFix` can apply. It reformats code 0.2.0 joined,
  so the upgrade notes say to run `stlFmt` once.
- `stlFix`: a separate compile pass with Error Prone's patching, then `stlFmt`.
  It patches a named list of checks, runs outside `stlCheck` and the build
  cache, and a second run changes nothing.
- JSpecify on every source set NullAway checks, not only main and test.
- The lines Sterling prints share one format, `file:line [Tool:Rule] message`,
  versioned like the `stlInfo` JSON. javac's own lines are documented, not
  rewritten.
- A documented GitHub Actions recipe: pull request annotations first, SARIF
  upload where code scanning is available.
- SpotBugs findings and coverage shortfalls reported through Gradle's
  Problems API, which already carries javac's. The API is incubating, and
  Gradle 9.9 deprecated some calls Sterling uses; a change in it can't fail a
  build, because the reporter is created inside a guarded `try`.
- `stlInfo` reports null-safety progress: how many main packages are
  `@NullMarked`.

**Done when** no release merges itself without the full matrix (rule 8),
`SECURITY.md` and the "Sterling in plain Gradle" page exist, and the release
checklist includes a local run on the latest JDK and the next Gradle.

### v0.4.0 — New-code gates

Released 2026-11-29.

Scope and acceptance criteria: [`docs/plans/v0.4.0.md`](docs/plans/v0.4.0.md).

- New-code coverage: with `coverage.newCodeFrom` set, `stlCov`'s thresholds
  apply to lines changed since the merge base with that ref. This replaces
  coverage ratcheting, which would need CI to commit state back. The plan
  names the existing plugins evaluated for it, and the tests cover a shallow
  clone, a missing ref, renamed files and a change with no executable lines.
- A Windows cell in CI, and the OpenSSF Scorecard badge.
- Isolated Projects: Sterling's own violations fixed (it read the root
  project's `layout` and other projects' tasks from the task graph), and a
  multi-module functional test with `--isolated-projects` on Gradle 9.7 and
  later, and declared on the Plugin Portal. Tested, not yet promised (see
  1.0.0).
- From reviewing 0.3.0: `stlLint` compiles every source set, and Sterling
  warns when applied to a Kotlin or Android module.

**Done when** a service below the threshold overall passes `stlCov` in a pull
request whose changes are covered and fails in one whose changes aren't, on
Linux and Windows.

0.4.1 carries the fixes from reviewing 0.4.0, and two more left from that
review: coverage summaries in the Problems report name their project, and
`stlCovNewCode` passes without a coverage report when both thresholds are 0,
as `stlCovSummary` is skipped without one.

### v0.5.0 — Closing the @NullMarked loop

Released 2026-12-03.

Scope and acceptance criteria: [`docs/plans/v0.5.0.md`](docs/plans/v0.5.0.md).

Take an adopted service from "no package is `@NullMarked`" to "every package
is", and lock it there.

- Spring Boot AOT: `stlLint`, `stlFix`, `stlFmt` and `stlFmtCheck` leave the
  `aot` and `aotTest` source sets out, so none runs `processAot` or
  `processTestAot`. `compileAotJava` and `nativeCompile` still work.
- `nullAway.requireExplicitNullMarking`, opt-in and off in every profile:
  NullAway's `RequireExplicitNullMarking` on `main` only, so a new package
  can't slip in unmarked.
- `stlInfo` lists the unmarked packages and counts `@NullUnmarked` ones, in
  text and in `--json`.
- A `null-mark-packages` agent skill: marks a bounded batch of packages,
  leaf first, one commit each.

**Done when** a service migrates its unmarked packages in bounded, reviewable
commits with the agent plugin, locks `main` with
`nullAway.requireExplicitNullMarking = true` while leaving test packages
unmarked, and runs `stlLint` and `stlFix` on an AOT project without
`processAot` or `processTestAot`.

### v0.6.0 — A green gate means green

Released 2026-12-05.

Scope and acceptance criteria: [`docs/plans/v0.6.0.md`](docs/plans/v0.6.0.md).

Close the cases where `stlCheck` passes and shouldn't, and make the breaking
changes that are cheap only before 1.0.

- Code without tests fails the gate, and `stlCheck` always runs the tests, with
  coverage off too. Merged in
  [#93](https://github.com/balakmran/sterling/pull/93).
- Coverage counts tests in another module, so a module tested from
  `:integration-tests` no longer has to turn its coverage off.
- Code under any `build/generate*` directory counts as generated, for all the
  tools.
- `coverage.newCodeFrom` no longer defaults to `format.ratchetFrom`.
- `errorProne { error(...) }` and `warn(...)` set a check's severity and respect
  `errorsAsWarnings`. They replace the `disabledChecks` property; `disable(...)`
  stays.
- `coverage.instructionFloor`, an optional minimum for the whole project while
  `newCodeFrom` is set. The first to drop if the release runs long.
- The agent skills drop `sterling` from their names: `adopt`, `fix-findings`,
  `upgrade` and `conventions`.

**Done when** no known case passes the gate wrongly, and each one found has a
functional test.

### v0.7.0 — One findings file

Released 2026-12-07.

Scope and acceptance criteria: [`docs/plans/v0.7.0.md`](docs/plans/v0.7.0.md).

- A findings file per module, with the tool, rule, file, line and message,
  written even when the gate fails. It replaces the shell parser two agent
  skills each carry a copy of.
- `stlSecBaseline` writes or refreshes the SpotBugs baseline. Copying the report
  by hand loses the known findings, because the report leaves them out.

Before starting it, try 0.6.0 on projects the maintainer doesn't own, Conductor
first. What they hit comes before this milestone's features. Already found, by
gating Sterling's own build:

- Turn off Error Prone's `JavaxInjectOnAbstractMethod` and
  `InjectOnConstructorOfAbstractClass` when `java-gradle-plugin` is applied.
  Gradle injects services into abstract `@Inject` getters and through `@Inject`
  constructors on abstract classes. The first check is an error on every
  plugin written in Java; the second is a warning, which fails under
  `warningsAsErrors`. A `fix:`, with a functional test and a line in
  `docs/error-prone.md`, which also says a `buildSrc` applying only `java` isn't
  covered. The switch is a convention set by `withPlugin` and put before the
  project's own checks, so it works in either plugin order and an explicit
  severity still wins; the test covers both orders and turning a check back on.
  Sterling's own build is gated by the previous release, so it drops its
  `disable(...)` and `ProblemsReporter`'s suppression in the bump after the
  release that has the fix. Merged in
  [#116](https://github.com/balakmran/sterling/pull/116), to ship with 0.7.0.

**Done when** the agent skills read findings from the file on `LENIENT` and
`STANDARD`, on Linux and Windows, and a refreshed baseline loses no known finding.

### v0.8.0 — Release candidate

Released 2026-12-09.

Scope and acceptance criteria: [`docs/plans/v0.8.0.md`](docs/plans/v0.8.0.md).

No features: fixes from outside projects, then the DSL freeze. The tool pins
were checked first, so the trials and fixes run on the versions 1.0 ships;
each was already the latest stable release (2026-12-07).
The trial on Spring Boot Admin
([review](docs/reviews/v0.7.0-spring-boot-admin.md)) found the two largest fixes:
`STRICT`'s `-Werror` hid every Error Prone and NullAway finding behind a javac
warning, and the findings file could hold stale and duplicate entries.

**Done when** no setting is expected to change before 1.0.

### v0.9.0 — Fixes before 1.0

Released 2026-12-12.

No new settings or tools: what an audit of 0.8.0 found, and one rename while it's
still cheap. No plan of its own; the [upgrade notes](docs/upgrading.md#080-to-090)
list every change.

- `stlSec` and `stlSecBaseline` become `stlBugs` and `stlBugsBaseline`. The old
  names run the new tasks with a warning, and go in a later minor (see
  2026-12-18 in the decisions log).
- `stlFix` and the gate work with a `-Werror` the project's own build adds.
- Sources, `package-info.java` files and SpotBugs filters that aren't UTF-8 are
  read in their own encoding.
- `format.enabled = false` leaves the project's own Spotless Java format alone,
  and a second Java formatter beside Sterling's is warned about.
- Each of Sterling's errors links to its entry in the troubleshooting guide.

**Done when** every bug the audit found is fixed.

### v0.10.0 — Vulnerable dependencies, fixed through the gate

Released 2026-12-15.

A new skill in the agent plugin, and faster builds. No new settings or tasks, so
nothing 1.0 freezes changes.

- The `fix-cves` skill finds dependencies with known vulnerabilities and bumps
  them one at a time, keeping a bump only when `stlCheck` passes. A bump that
  breaks the app, or a major one, is undone and reported with what it needs.
- The scan matches versions against a downloaded copy of
  [OSV's](https://osv.dev) public database, so nothing about a project is sent
  anywhere. It isn't a task and never runs in `stlCheck` (rule 5).
- JaCoCo instruments only the project's classes, SpotBugs leaves more CPU time to
  the tests, and Error Prone and NullAway stay loaded between compiles.

**Done when** an agent commits exactly the bumps that hold on a service with
vulnerable dependencies, and reports what each of the others needs.

### v0.12.0 — Contracts checked before 1.0

Released 2026-12-17.

Scope and acceptance criteria: Phase 1 of
[`docs/plans/evals-and-verification.md`](docs/plans/evals-and-verification.md).

No new settings or tasks. The contracts 1.0 freezes are checked by machine
before they are frozen, and a fix they force ships while it is still cheap.

- JSON Schemas for `stlInfo --json`, the findings file, and the agent scripts'
  `cves.json`, `outcomes.json`, `Detect.java` and `Coverage.java` output. The
  docs' samples and real output are validated against them, and a breaking
  change to a v1 schema fails a test. A flaw they find in a contract is fixed
  here, with an upgrade note.
- `fix-cves`'s version matching moves out of its init script into `Scan.java`,
  and property tests check it: `Versions.compare` is a total order, and
  `lowestClean` and `newestCleanPatch` keep their invariants. The `Outcomes.java`
  allowlist is fuzzed, and `CompileFindings` gets stateful tests.
- ArchUnit rules enforce the plugin authoring rules in `CLAUDE.md`: no
  `afterEvaluate`, no `Project` captured by a task action, `@NullMarked` on
  every package, every task property annotated.

The plan's later phases (the eval harness, Copilot CLI and Codex evals,
mutation testing) are test, CI and build work with no release of their own;
they land on `main` when ready. The Copilot CLI and Codex evals still come
before 1.0.

**Done when** every schema validates its producer's real output and the docs'
samples, the property and stateful tests pass in `./gradlew build`, and the
ArchUnit rules pass on Sterling's own plugin.

### v0.14.0 — A gate for new code

Released 2026-12-31.

Scope and acceptance criteria: [`docs/plans/v0.14.0.md`](docs/plans/v0.14.0.md).

- `errorProne.newCodeFrom` and `spotbugs.newCodeFrom`: only findings on lines
  changed since a git reference fail the gate, as coverage already can.
- `sterling.newCodeFrom`, one Gradle property that sets it for every tool.
- `newCode` and `helpUri` in `findings.json`.

**Done when** Conductor passes `STANDARD` with no source fix and no baseline, and
a new bug in it still fails.

### 0.x — Adoption and feedback

Sterling stays on 0.x while outside teams adopt it, and keeps shipping minor
releases. 1.0 freezes the contracts below, so it should wait until people other
than the maintainer have used them and had the chance to ask for changes.

- **Each minor is picked from feedback,** in this order: what stopped an
  adopter, what slowed one down, then items from the "Later" list below that
  an adopter asks for. Rules 1 and 4 still hold: a new tool or rule set starts
  off in `STANDARD`.
- **0.x compatibility.** A setting, task name, Gradle property or JSON schema
  field is renamed or removed only after it has printed a deprecation warning
  for at least one minor, with an upgrade note. A profile default can change in
  a minor, with an upgrade note. Rule 7 covers new findings. The README and
  `docs/index.md` state this, so a team can adopt 0.x without waiting for 1.0.
- **Feedback channels:** GitHub issues, linked from the README's status note,
  with a form for bugs and one for feedback, plus GitHub Discussions once
  they're turned on.
- **Launch at 0.x.** Personal invitations to Spring Boot 4 teams first; a
  public post asking for feedback once two outside teams run Sterling. Channels
  that want a stable release wait for 1.0.

### v1.0.0 — Stable

From 1.0 these change only in a major release: the plugin ID, the
`sterling { }` DSL, the `stl*` task names, the `sterling.profile`,
`sterling.newCodeFrom` and `sterling.coverage.newCodeFrom` properties, the `sterlingTestedBy`
configuration, the `stlInfo --json` schema, the findings file's schema, the
console line format, and the Gradle and Java floors. A setting is deprecated
with a warning for at least one minor before it is removed. Findings are not part of the promise: a minor release may
raise a tool and fail a build that changed nothing (rule 7). Fixes go to the
latest minor only.

- Promise Isolated Projects support (the README and this stability list) once
  Gradle stabilises it. It has been incubating since Gradle 9.7.0, may gain
  constraints in a minor release, and has no date for stable; Sterling is
  tested with it, and declares it on the Plugin Portal, from 0.4.0. If Gradle
  hasn't stabilised it by 1.0, the promise waits and 1.0 doesn't.
- More examples beside the 0.2.0 one: a multi-module service and a brownfield
  before-and-after.
- Before 1.0, as its own pull request rather than a release: the agent plugin's
  open checks in Copilot CLI and Codex, `fix-cves` included. Done: the build-cache relocation test
  (`RelocationTest`, which found nothing to fix), the overhead numbers
  ([Performance](docs/performance.md)) and the documentation
  site (Zensical on GitHub Pages, live since 2026-11-30; plan:
  [`docs/plans/docs-site.md`](docs/plans/docs-site.md)).

**Done when** the DSL has gone two minor releases without a breaking change,
two projects the maintainer doesn't own have upgraded
across a minor using only the upgrade notes, and no adopter's request to change
a contract on the list above is still open. There is no date: 1.0 waits for
adopters, not the calendar.

### Later — Curated extra rules, opt-in

None of these is scheduled. Each can come in a 0.x minor when an adopter asks
for it, or after 1.0.

- Checkstyle for what google-java-format and Error Prone leave: naming, banned
  imports (non-JSpecify nullness annotations, `sun.*`), and Javadoc on public
  API for libraries. Off in `STANDARD` until it's proven quiet.
- `sterling-rules`, published to Maven Central, arrives with Checkstyle if IDE
  sharing is wanted; otherwise the config ships as a plugin resource.
- Spotless `misc` (trailing whitespace, final newline).
- A settings plugin, only if a multi-module build can't share Sterling's
  version and settings through a convention plugin in `build-logic`. Whatever
  ships must work with Isolated Projects.
- A reason required for each suppression, NullAway's and SpotBugs's included.
- A warning when a library uses JSpecify without exposing it as `api`.
- Migration guides from `ru.vyarus.quality` and Palantir Baseline, when
  someone asks for one.

## Decisions log

| Date | Decision | Why |
|---|---|---|
| 2026-11-11 | One plugin ID, `dev.balakmran.sterling`, from 0.1.0 | A second, tool-less ID would add nothing: the tools already wait for `java` |
| 2026-11-11 | `JSpecifyMode` on in `STRICT` only | Spring's guidance; most NullAway false positives come from it |
| 2026-11-11 | `format.style` offers `GOOGLE` and `AOSP` | Lowers the reformat cost for 4-space codebases without a new pin |
| 2026-11-11 | Checkstyle moves from 0.2 to 0.5, opt-in | Small gap over google-java-format and Error Prone; adoption work comes first |
| 2026-11-11 | Spring support lives in the main plugin | Everything planned for Spring is harmless elsewhere or keyed off the Boot plugin |
| 2026-11-11 | FindSecBugs dropped; `stlSec` keeps its name | Slow releases, CodeQL covers it; renaming isn't worth the churn |
| 2026-11-11 | Tool bumps that can change findings are minor releases | A new Error Prone check or a formatter change fails builds that changed nothing |
| 2026-11-11 | Console summary for SpotBugs and coverage moves from 0.3 to 0.2 | "Open the HTML report" is a first-hour reason to back out, and agents can't read it |
| 2026-11-11 | The Spring Boot 4 example moves from 1.0 to 0.2 | Target users are closed-source services; without it there is no public proof |
| 2026-11-11 | Spotless `misc` and `kotlinGradle` move from 0.2 to 0.5 | Breadth, and `kotlinGradle` adds a formatter pin; adoption work comes first |
| 2026-11-11 | No Maven support | A Maven plugin is a second codebase with its own lifecycle; one maintainer can't keep both tested every month |
| 2026-11-15 | `CustomContractAnnotations` dropped from 0.2.0 | NullAway accepts any annotation named `Contract` since 0.12.11, so setting it is redundant; a functional test proves Spring's is honoured |
| 2026-11-15 | An agent plugin ships with 0.2.0, at the same version | Adopting Sterling on a real service is the milestone's goal; skills do the reformat, config removal and measured thresholds that teams back out of by hand |
| 2026-11-15 | The agent plugin is installed at user scope from a separate marketplace repository | Every agent has its own plugin manager; nothing is written into consumer projects |
| 2026-11-26 | Rule 8: every release passes the full matrix, one cell in CI and three locally; consumer-classpath bumps wait out a cooldown | The README promises Gradle 9.0 and latest with Java 21 and 25, but patch releases merged themselves after one CI cell. Running all four cells in CI costs Actions time and slows every PR, so the other three stay local |
| 2026-11-26 | Dependency-only release PRs no longer merge themselves | Reverses 0.2.0's "patch releases with no manual step": nobody runs `functionalTestLocal` in an automated path. Dependabot's own PRs still auto-merge; the full matrix runs once, before the release |
| 2026-11-26 | Rule 5 allows a git ref the project names | `ratchetFrom` already reads one, and new-code coverage needs one |
| 2026-11-26 | `LENIENT` demotes Error Prone errors to warnings, in 0.3.0 | Error-level findings failed compilation on every profile, so adding Sterling could fail the first commit; `LENIENT` exists to avoid that |
| 2026-11-26 | SpotBugs baseline moves from 0.4 to 0.3 | It exposes an existing SpotBugs setting and lowers the adoption wall more than the 0.3 presentation work |
| 2026-11-26 | `formatAnnotations()` off by default from 0.3.0; `format.formatAnnotations` turns it on; type-use placement through Error Prone's `AnnotationPosition`, opt-in | google-java-format is the Google style guide's formatter and never breaks its column limit. Spotless's step guesses type-use annotations by simple name, and its list includes Jakarta's constraint names, so stacked `@NotBlank @Size` were joined into 150-column lines the gate accepted. `AnnotationPosition` identifies type-use annotations by `@Target`, as the guide does. Trimming the name list or re-wrapping after the step was rejected: both keep the name-based guess. A minor release, since it reformats code (rule 7) |
| 2026-11-26 | The Problems API goes into 0.3.0 for SpotBugs and coverage only, guarded so it can't fail a build | Still incubating in 9.9.1, but its reporting interfaces are unchanged since 9.0.0, and Gradle already reports javac's findings through it |
| 2026-11-26 | `AddNullMarkedToPackageInfo` dropped from `stlFix` | It reports only existing `package-info.java` files, not missing ones, and its patch didn't apply on the example service; `stlInfo` lists the packages instead |
| 2026-11-26 | One console format covers Sterling's own lines; javac's are not rewritten | Agents, IDEs and CI matchers already parse javac's format |
| 2026-11-26 | Aggregated SARIF dropped | GitHub accepts one upload per module, each with its own category |
| 2026-11-26 | 0.4.0 split: new-code coverage alone; multi-module aggregation in 0.5.0 | New-code coverage is the largest item on the roadmap, and five features in one milestone would slip |
| 2026-11-26 | Checkstyle, `sterling-rules` and Spotless `misc` move after 1.0 | All are opt-in and additive (rule 4), so they don't need to come before the DSL freeze |
| 2026-11-26 | PMD 7, Picnic's Error Prone Support and the `kotlinGradle` format dropped | Each adds a pin to bump every month for a small gap (rule 1); revisit when a user asks |
| 2026-11-26 | 1.0 defines what is stable and drops "five public projects" | Adopters are mostly closed-source, and findings can't be part of the promise under rule 7 |
| 2026-11-26 | Android and Kotlin source modules named as not supported | Sterling activates on Kotlin JVM modules and does nothing on Android without saying so |
| 2026-11-26 | NullAway's severity follows `errorProne.errorsAsWarnings` | Sterling sets `NullAway:ERROR` explicitly, and an explicit severity is applied after `-XepAllErrorsAsWarnings`, so the blanket demotion alone left NullAway failing compilation on `LENIENT` (found in step 3) |
| 2026-11-26 | `stlFix` patches `AnnotationPosition`, `EmptyBlockTag`, `MissingOverride`, `OperatorPrecedence`, `PatternMatchingInstanceof` and `UnnecessaryParentheses` | Each was shown to patch in a functional test on Error Prone 2.52.0 and again on 2.53.0, and keeps behaviour. Checks that remove or reshape code (`UnusedVariable`, `UnnecessaryLambda`, `ClassCanBeStatic`) are out. `stlFix` adds `-nowarn`, because `-Werror` stops Error Prone writing patches |
| 2026-11-26 | Printed paths are relative to the root project, not the module | A CI matcher, an IDE or an agent opens a file from the repository root; in a single project nothing changes |
| 2026-11-26 | The Problems API reporter is built from a separate class, in a `try` that catches `LinkageError` and `ObjectInstantiationException` | Gradle 9.9 deprecated `ProblemGroup.create`, `ProblemId.create` and `severity`, and from 9.7 every reported problem shows as a warning, so the details carry SpotBugs's rank. A task class naming a missing API type fails at decoration, which can't be caught |
| 2026-11-26 | IntelliJ's google-java-format plugin 2.0.0.x is the one to install | It bundles the formatter Sterling pins, and it can't be pointed at another version, so an older plugin disagrees with `stlFmtCheck` |
| 2026-11-27 | The release workflow runs by hand, not on every push to `main` | release-please rebuilt its PR after every merge, and each rebuild started the PR's full CI; it also overwrote the hand-written "Can change findings" note. A release now takes two runs: one to open the PR when the changes are ready, one after it merges |
| 2026-11-28 | The fixes from reviewing 0.3.0 ship as 0.3.1; 0.4.0 stays new-code gates | All of them are fixes, which release-please releases as a patch, and renumbering the later milestones for them would move work already planned |
| 2026-11-28 | New-code coverage is Sterling's own task, not Delta Coverage | Delta Coverage must be applied to the root project, reads every project's sources, and puts Kotlin, CoverJet, Jackson and OpenCSV on the consumer's classpath. JGit is already there through Spotless, and Sterling already parses JaCoCo's XML |
| 2026-11-28 | With a base ref, the existing thresholds apply to new code; no second pair | One pair to set, as SonarQube's default gate; a brownfield project keeps 80% for new code without lowering it to the legacy figure |
| 2026-11-28 | `coverage.newCodeFrom` defaults to a Gradle property, then to `format.ratchetFrom` | No shared `baseRef`, so `format.ratchetFrom` keeps its meaning before the 1.0 freeze; CI can pass the PR's base without a script change |
| 2026-11-28 | `stlLint` on every source set and the Kotlin and Android warning join 0.4.0 | Left open by 0.3.1; each is small. The warning reverses 0.3.0's "docs only" |
| 2026-11-28 | Isolated Projects tested from 0.4.0, not 0.5.0; promised at 1.0 only if Gradle has made it stable | A two-module run on Gradle 9.9.3 with diagnostics found only Sterling's own two violations; Spotless, SpotBugs, Error Prone and JaCoCo reported none. Gradle calls the feature incubating and may add constraints in minor releases, so a test catches regressions but a promise would outrun Gradle's |
| 2026-11-29 | `newCodeFrom.convention(null)` turns new-code coverage off while `format.ratchetFrom` is set; no extra setting | Gradle falls back to the convention on `set(null)` and `unset()`, and `unsetConvention()` is incubating. A boolean would exist only to undo a default and would join the DSL frozen at 1.0 |
| 2026-11-29 | New-code coverage ignores line-ending and trailing-blank changes, follows uncommitted renames, and skips files `.gitignore` matches | JGit applies `core.autocrlf` but not `.gitattributes`' `eol`, and its rename detector reads blobs only; Spotless's ratchet judges whole files, so the two differ by design and `tools.md` says how |
| 2026-11-29 | No 0.5.0; coverage aggregated across modules is dropped | Each module's gate works with Isolated Projects from 0.4.0, and Gradle's `jacoco-report-aggregation` already writes a combined report. Gating it needed each module's excludes carried to the aggregating project as variants, test suites merged by name, and a multi-module build to dogfood on, which the maintainer doesn't have. Without it, 0.5.0 held only fixes and docs, which release as patches or not at all |
| 2026-11-29 | The documentation site, a build-cache relocation test and overhead numbers land before 1.0, not in a milestone | None changes behaviour, so none needs a release of its own |
| 2026-11-29 | The settings plugin moves after 1.0, still conditional | The `build-logic` recipe in `adopting.md` shares Sterling's version and settings and has a functional test; no multi-module build has shown it falls short. A settings plugin is a second plugin ID, which rule 6 allows only when the first would be wrong |
| 2026-11-29 | Two leftovers from reviewing 0.4.0 join 0.4.1 | Both are fixes: coverage summaries in the Problems report don't name their project in a multi-module build, and `stlCovNewCode` failed on a missing report even when both thresholds are 0 |
| 2026-11-30 | The guide moves from `docs/guide/` to `docs/` and is published at `balakmran.github.io/sterling` on each release, unversioned | `docs/` is Zensical's default layout, and a site that follows releases matches the version on the Plugin Portal, not `main`. The Markdown stays the source and reads the same on GitHub |
| 2026-11-30 | 0.5.0 restored, around null marking | Reverses 2026-11-29's "No 0.5.0". Moving from no packages `@NullMarked` to all of them is the next wall after 0.4.0's day-one ones (rule 2), and `nullAway.requireExplicitNullMarking` must ship before the 1.0 DSL freeze. Coverage aggregation stays dropped |
| 2026-11-30 | `RequireExplicitNullMarking` becomes `nullAway.requireExplicitNullMarking`; off in every profile, `STRICT` included | Reverses 0.2.0, which left it to `options.errorprone`. Naming it by hand has three traps: on every `JavaCompile` it demands a `package-info.java` in test source sets; it lives in `nullaway.jar`, so `nullAway.enabled = false` makes Error Prone reject the name; and an explicit severity beats `-XepAllErrorsAsWarnings`. The setting applies it to `compileJava` only, while NullAway is active, as a warning under `errorsAsWarnings`. Off in `STRICT` too (rule 4): turning it on fails every build with an unmarked package |
| 2026-11-30 | `AcknowledgeRestrictiveAnnotations` on whenever NullAway is active | `STRICT` already had it through `JSpecifyMode`; on the other profiles `@NullMarked` code ignored a `@Nullable` return from an unmarked package or a jar. It can add findings (rule 7), and was quiet on both dogfood services, which are small |
| 2026-11-30 | Spring AOT source sets are left out of `stlLint`, `stlFix`, `stlFmt` and `stlFmtCheck` | 0.4.0's every-source-set compile pulled `processAot` and `processTestAot` into `stlLint` and `stlFix`, and Spotless's default target reached `processAot` through the generated directory; Error Prone already skips `build/generated`, so the cost bought nothing. Picked by source set name, not by path, because Gradle adds `src/aot/java` beside the generated directory |
| 2026-11-30 | Generated code outside `build/generated` stays checked; the docs tell OpenAPI Generator users to set `outputDir` | Widening `GENERATED_PATHS` would change findings for every project. The generator's default `outputDir` is outside it |
| 2026-11-30 | `JSpecifyUnrecognizedAnnotationLocation` not added in 0.5.0 | Opt-in under rule 4, and a project can already turn it on through `options.errorprone`; the `null-mark-packages` skill fixes by hand the locations it would flag |
| 2026-11-30 | No Gemini manifest; Cursor manifest and a Markdown gate summary deferred | `gemini extensions install` needs the manifest at the repository root, so it can't install from `agent-plugins/sterling/`. Cursor waits on the open Copilot CLI and Codex checks and on cross-repo pointers in its marketplace. A summary needs a `BuildService` and `BuildEventsListenerRegistry`, since a finalizer on `stlCheck` never runs when it fails |
| 2026-12-03 | `AcknowledgeRestrictiveAnnotations` stays off on `LENIENT` and `STANDARD` | Reverses 2026-11-30. On Conductor (239 main packages marked for the test) it added 19 findings in main code, of which 18 were false alarms, such as OkHttp's `MediaType.parse` of a constant. On `STANDARD` they fail the build (rule 4). A project can turn it on with `options.errorprone` |
| 2026-11-30 | v0.5.0 lands as stacked pull requests, one commit each | The steps depend on each other, and each is dogfooded and rebase-merged in order, as the plan's work breakdown says |
| 2026-12-04 | 0.6.0, 0.7.0 and 0.8.0 planned before 1.0 | Two independent studies of 0.5.0 found cases where `stlCheck` passes and shouldn't. Those come first, then a findings file and a SpotBugs baseline task, then a release with no features |
| 2026-12-04 | A module can count another module's tests; combined coverage reports stay dropped | Narrows 2026-11-29. Since #93 a module tested only from another one fails unless its coverage is off, which is a false pass of its own. Excludes stay with the module that owns the code, so the technical objections to aggregation don't apply. It worked in a prototype with Isolated Projects |
| 2026-12-04 | Any `build/generate*` directory holds generated code | Reverses 2026-11-30. OpenAPI Generator, jOOQ, Avro and ANTLR all write outside `build/generated` by default, and every tool then checks their output |
| 2026-12-04 | `coverage.newCodeFrom` stops defaulting to `format.ratchetFrom`; the Gradle property stays | Reverses 2026-11-28. Formatting only changed files says nothing about coverage, and separating the two needed `newCodeFrom.convention(null)` |
| 2026-12-04 | `coverage.instructionFloor` planned for 0.6.0 | Narrows 2026-11-28's one pair of thresholds. With `newCodeFrom` set, deleting some of the tests still passes |
| 2026-12-04 | 1.0 no longer waits three months without a breaking change | The maintainer's call. Two minor releases without one, and two outside projects upgrading, still apply |
| 2026-12-06 | Error Prone's two `@Inject` checks are off when `java-gradle-plugin` is applied | Both reject Gradle's own service injection (abstract `@Inject` getters, an `@Inject` constructor on an abstract class), which is how Gradle documents it: the first is an error, so any Java plugin or `build-logic` failed `stlLint` out of the box, and the second fails it under `warningsAsErrors`. Reacting to the plugin follows rule 6 and the Lombok precedent. Off everywhere would hide a real finding in Dagger or Guice code. No setting, so the DSL freeze doesn't apply; it removes findings, so it can ship as a patch |
| 2026-12-06 | 0.7.0 reads javac's findings from the lines it prints, through the compile task's logging, and merges incremental compiles by the class files each one rewrote | Gradle has no in-build way to read the problems it reports, and the printed lines are the one source that worked both in the Gradle process and in a compiler daemon, with the configuration cache. An incremental compile reports only what it recompiles, and in a parallel build every listener sees every module's lines, so each compile keeps its own sources' findings and merges the rest |
| 2026-12-06 | `stlSecBaseline` needs `spotbugs.baselineFile` set, and writes the baseline without timestamps or absolute paths | A default path would hide which baseline is in use. SpotBugs matches a finding by what it is, so the stripped file works, and a refresh then changes only where a finding changed or moved |
| 2026-12-06 | `fix-findings` and `null-mark-packages` need Sterling 0.7.0 | Keeping `findings.sh` for older projects would keep the parser the file replaces; the `upgrade` skill gets them there |
| 2026-12-06 | The findings file's paths are relative to the module, and `stlInfo --json` gains `projectDir` | The report paths in `stlInfo --json` already are, and a compile's findings restored from the build cache must not depend on where the root is |
| 2026-12-06 | javac's `-Xmaxwarns` and `-Xmaxerrs` go to 10,000 on every profile | Its default of 100 each would cap the file, and the console then lists what the file does |
| 2026-12-06 | The findings file's schema joins the 1.0 stability list | Agents and CI read it as they read `stlInfo --json` |
| 2026-12-06 | No 0.6.1: the `@Inject` fix and the Conductor fix ship with 0.7.0 | The maintainer's call. Sterling's own build drops its two `@Inject` workarounds in the bump after 0.7.0 |
| 2026-12-07 | v0.8.0 refreshes the tool pins first | They haven't moved since v0.3.0; the trials and fixes should run on what 1.0 ships |
| 2026-12-07 | NullAway keeps checking test code, with no setting | A setting is a feature in a release candidate; Spring checks its tests too, and `nullaway.md` documents the fixes |
| 2026-12-07 | 1.0's gates (outside upgrades, relocation test, overhead numbers, other agents' checks) don't gate 0.8.0 | An upgrade to 0.8.0 needs 0.8.0 released; the others are their own PRs before 1.0 |
| 2026-12-11 | `stlSec` and `stlSecBaseline` become `stlBugs` and `stlBugsBaseline` in 0.9.0; the old names warn and go in 1.0 | Reverses 2026-11-11. Without FindSecBugs, "sec" reads as a security scan, which SpotBugs isn't, and 1.0 freezes the task names |
| 2026-12-11 | The `stlBugs` rename doesn't restart 1.0's count of two minor releases without a breaking change | The old names still run the new tasks. Only a build script that adds to the gate through `tasks.named("stlSec")` has to change, and the upgrade notes say so |
| 2026-12-12 | Vulnerable dependencies are fixed by an agent skill, in 0.10.0; no scan in the gate | An advisory published overnight would fail a build that changed nothing (rule 5), and finding the version that still works takes judgement a task doesn't have. It changes no setting or task, so it doesn't touch what 1.0 freezes |
| 2026-12-15 | The agent skills' scripts are Java source files run with `java`, not Bash | Reverses the agent plugin plan's "Bash only". Agents on Windows work in PowerShell, where `bash` is missing or is WSL's launcher, without the Windows JDK and Gradle settings. Every skill needs a JDK already, and `java X.java` runs the same in every shell; PowerShell copies would duplicate the scripts and meet execution policies. Java 17 language, so a JDK below 21 still runs them and says so |
| 2026-12-16 | Phase 1 of the evals and verification plan ships as 0.12.0, a minor; its later phases have no release | The schemas may force contract fixes, which must land before 1.0 freezes them. Moving `fix-cves`'s matching into `Scan.java` changes shipped agent-plugin code. A clean minor also counts toward 1.0's two minors without a breaking change. The eval harness, Copilot CLI and Codex evals and PITest change nothing that ships, so they land on `main` when ready; the Copilot CLI and Codex evals still come before 1.0 |
| 2026-12-18 | Sterling stays on 0.x while outside teams adopt it; 1.0 has no date and adds "no open contract request" to its done-when; "After 1.0" becomes "Later", open to any minor; launch at 0.x; `stlSec` and `stlSecBaseline` go in a later minor, not at 1.0 | The maintainer's call. 1.0 freezes contracts no outside team has used yet, and the adoption plan held every launch for 1.0, so feedback couldn't arrive before the freeze. A written 0.x compatibility policy (a deprecation warning for at least one minor before a rename or removal) gives adopters the assurance 1.0 would |
| 2026-12-26 | CodeQL runs on the Java code and the workflows, through GitHub's default setup, and zizmor on the workflows | Reverses 0.4.0, which left CodeQL out as work to raise a score. The agent plugin's scripts now run on other people's machines, and `release.yml` holds the publishing key |
| 2026-12-28 | Pull requests run all four test cells in CI, not one; `functionalTestLocal` is gone | Reverses 2026-11-26. The other three took 10 to 19 minutes on the maintainer's machine before each PR, about 10 hours in 20 days, and CI runs them while other work goes on. `main` still runs one cell, so the Actions cache stays under its limit |
| 2026-12-28 | The new-code gate for Error Prone, NullAway and SpotBugs is 0.14.0, before an adopter asks for it | An exception to picking minors from feedback. The Conductor trial already showed the wall: 29 Error Prone errors to clear before `STANDARD` could pass. A team that stops there is unlikely to file an issue |
