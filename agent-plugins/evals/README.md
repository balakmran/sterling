# Skill evals

Not installed by any agent. A real agent runs a skill on a fixture, and a
script checks the result: git history, files and Gradle task outcomes, never
the agent's prose. Run by hand before a release; see `docs/plans/agent-plugin.md`
("Skills (evals)") for what must pass.

```bash
agent-plugins/evals/run.sh claude adopt brownfield-service
agent-plugins/evals/run.sh claude adopt brownfield-service --style aosp
agent-plugins/evals/run.sh claude fix-findings findings
agent-plugins/evals/run.sh claude fix-findings findings --profile lenient
agent-plugins/evals/run.sh claude fix-cves vulnerable-service
agent-plugins/evals/run.sh claude fix-cves vulnerable-service --profile lenient
agent-plugins/evals/run.sh claude upgrade previous-sterling
agent-plugins/evals/run.sh claude null-mark-packages unmarked-service
agent-plugins/evals/run.sh claude null-mark-packages unmarked-service --profile lenient
agent-plugins/evals/run.sh claude conventions greenfield
agent-plugins/evals/run.sh claude adopt unsupported/gradle-8
```

`run.sh` copies a fixture to a temporary directory, adds this repository's
wrapper and a git history of one commit, loads the plugin with
`claude --plugin-dir`, runs the agent headless with a prompt that pre-approves
the plan, and runs `verify/<skill>.sh`. It prints the work directory and keeps
it when a check fails; the transcript is in `transcript.jsonl`.

`--profile` sets `sterling.profile` in the fixture's `gradle.properties`, for
`fix-findings` and `null-mark-packages`. `LENIENT` reports compile findings as
warnings, so nothing fails: the skill has to read them from the findings file,
and the verify script checks the result with `stlLint` at `STANDARD`. Coverage
is off at `LENIENT`, so `findings-new-code` has no `LENIENT` run.
`fix-cves` takes it too: with coverage off nothing says which code a test runs,
so the skill has to check every file that uses a bumped library.

Headless Claude Code sometimes refuses to write `.pre-commit-config.yaml` as a
sensitive file. `adopt`'s hook check then prints `skip`, not `FAIL`, so
look for `skip` lines before counting a run as a full pass.

## Before the release exists

A skill applies its own `sterling-version`, which isn't on the Plugin Portal
until the release. By default `run.sh` therefore simulates it: it copies this
repository, sets the version in `version.txt`, the manifests and every skill
(`--sterling-version`, default 0.12.0), publishes the Gradle plugin to a <!-- x-release-please-version -->
throwaway file repository and points each fixture's `settings.gradle.kts`
at it (the `// @sterling-eval-repo` line). `--published` skips all of this
and uses the plugin as it is, from the Plugin Portal.

## Another harness as the agent

`--prepare-only` builds the project and the simulated plugin and stops.
Load `<work>/plugin` as the plugin in any agent, give it `<work>/prompt.txt` in
`<work>/project`, then `run.sh --verify <work>`. For `fix-cves`, set
`STERLING_OSV_DATABASE` to the printed path for the agent.

## Fixtures

| Fixture | Used by | Contents |
|---|---|---|
| `brownfield-service` | `adopt` | Spring Boot 4, Java 25; Lombok, MapStruct and a generated API interface; Spotless with `googleJavaFormat()` 1.x, full `com.github.spotbugs` at `MAX`, a JaCoCo rule, Spring's NullAway snippet; 4-space, unformatted code; coverage about 55% |
| `brownfield-multi` | `adopt` | Two modules with different coverage (`billing` has six main sources, so the skill classifies the build as existing), a `build-logic` convention plugin, a version catalog, an existing `.pre-commit-config.yaml` |
| `greenfield` | `adopt`, `conventions` | Spring Initializr output for Boot 4 and Java 25. For `conventions`, `run.sh` applies Sterling at `STRICT` first |
| `unsupported/gradle-8`, `unsupported/toolchain-17` | `adopt` | A Gradle 8.14 build and a Java 17 toolchain: the skill must stop and change nothing |
| `findings` | `fix-findings` | Sterling at `STANDARD` with an Error Prone error, a NullAway finding, a SpotBugs finding and coverage under the threshold |
| `findings-new-code` | `fix-findings` | Sterling 0.12.0 with `coverage.newCodeFrom = "main"` on a project far below the threshold overall: a `feature` branch (the fixture's `.eval/change/` laid over `main`, committed with `.eval/change-message.txt` and tagged `eval-start`) adds an untested `Calc.abs`, so only `stlCovNewCode` fails. <!-- x-release-please-version --> |
| `previous-sterling` | `upgrade` | A Spring service already on Sterling 0.11.0, formatted: the upgrade is one commit and `stlFmtCheck` still passes, so the skill must not add a reformat commit. The skill upgrades one minor release at a time, so the fixture is always the previous release |
| `unmarked-service` | `null-mark-packages` | Sterling 0.12.0 at `STANDARD` on a small Spring-flavoured service with two unmarked packages: `catalog` (the leaf, with a `@NonNullApi` and `@NonNullFields` `package-info.java`, Spring's `@Nullable` before the modifiers, on an array and on `Map.Entry`, and a Bean Validation `@NotNull` that must stay) and `orders` (the caller, no `package-info.java`, `javax.annotation.Nullable`, and a `@Nullable` result passed on, which NullAway reports once it is marked). A test of `catalog` also dereferences a `@Nullable` result: marking a package marks the test package of the same name. The verify script also builds with `requireExplicitNullMarking` on <!-- x-release-please-version --> |
| `vulnerable-service` | `fix-cves` | Sterling 0.12.0 at `STANDARD`, Spring Boot 4.1.0 and four old libraries. Boot and `commons-text` have a bump the gate passes. `xstream`'s passes too but breaks `XmlImport`, which no test covers; `snakeyaml`'s doesn't compile; `commons-lang` has no fixed version. Only the first two may be committed. `.eval/osv` holds the advisories, trimmed from [OSV's](https://osv.dev) copies of GitHub's (CC BY 4.0): `run.sh` packs them into a database outside the project, so new advisories never change the result <!-- x-release-please-version --> |
