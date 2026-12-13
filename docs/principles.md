# Design principles

Why Sterling works the way it does. Each principle is a rule its releases
follow, with what it means for a build that applies it. The
[roadmap](https://github.com/balakmran/sterling/blob/main/ROADMAP.md) records
the decisions behind them.

## One gate, one profile

`stlCheck` is the one task that answers "is this ready?", the same way on a
laptop, in a pre-push hook and in CI. It's the only thing Sterling attaches to
`check`, and the tools never attach themselves, so `./gradlew build` runs each
check once.

One [profile](configuration.md#profile), `LENIENT`, `STANDARD` or `STRICT`,
sets the defaults of all five tools together. Every setting can still be set on
its own, and a value you set always beats the profile's.

## Versions tested together

Each release pins every tool, and passes its functional tests on Gradle 9.0 and
the latest, with Java 21 and 25, before it ships. You upgrade one version, not
five that may not work with each other.

A tool upgrade that can fail a build that changed nothing, such as a new Error
Prone check or a google-java-format that formats differently, comes as a minor
release, and [Upgrading](upgrading.md) says what may newly fail. A patch release
changes no findings. You can [pin a different tool
version](tools.md#using-a-different-tool-version) when you need one sooner.

## New checks start off

A check that isn't quiet on real code costs more in suppressions than it finds.
A new tool or check is off in `STANDARD` until it has run on real services and
proved quiet enough. For example:

- `nullAway.requireExplicitNullMarking` is off in every profile, `STRICT`
  included, since turning it on fails every build with a package not yet
  `@NullMarked`.
- NullAway's `AcknowledgeRestrictiveAnnotations` stays off in `LENIENT` and
  `STANDARD`: on one codebase of 239 marked packages, 18 of its 19 findings were
  false alarms.

## Lower the wall to adopt

Most teams give up on quality tooling at the first wall of findings or the
reformat diff, so Sterling lets a codebase arrive in steps:

- [One reformat commit](adopting.md#reformat-once) hidden from `git blame`, or
  [a ratchet](adopting.md#ratchet) that formats only the files a change touches.
- `LENIENT`, which reports Error Prone's errors without failing the build.
- NullAway [one `@NullMarked` package at a time](nullaway.md#tracking-progress).
- A [SpotBugs baseline](spotbugs.md#spotbugs-baseline) for the findings you
  already have.
- [Coverage thresholds on new code](coverage.md#new-code-coverage) only.

## Change or verify, never both

A task either changes your sources or checks them. `stlFmt` and `stlFix` change
them; `stlCheck` and every task under it only read. So a CI run can't quietly
rewrite the code it was checking, and `stlFix` refuses to run in the same build
as the gate.

## The gate is deterministic

Nothing in `stlCheck` depends on the network, the clock, or a file the build
writes back into the repository. Run it twice on the same commit and you get the
same answer. The one input from outside the sources is a git reference you name
yourself, such as `format.ratchetFrom` or `coverage.newCodeFrom`.

That's why the gate doesn't check dependencies for known vulnerabilities: an
advisory published overnight would fail a build that changed nothing. The agent
plugin [does it when you ask](vulnerabilities.md) instead, with the gate as the
test of each bump.

## Wrap the tools, don't replace them

Sterling applies the tools' own Gradle plugins (Spotless, `net.ltgt.errorprone`,
SpotBugs and JaCoCo) and adds `stl*` tasks that depend on theirs. Their task
names keep working, and so do their own settings blocks, such as `spotbugs { }`
or `options.errorprone`.

Where a healthy plugin or an upstream feature already does the job, such as
Spotless's ratchet or Error Prone's patching, Sterling exposes it rather than
building its own. If you outgrow Sterling, [Sterling in plain
Gradle](plain-gradle.md) gives the same setup as build scripts to copy.

## A good Gradle citizen

- Every task works with the configuration cache, and nothing uses
  `afterEvaluate`, so the `sterling { }` block can sit anywhere in the build
  script.
- A tool you turn off resolves nothing: its jars aren't downloaded.
- Sterling reacts to the `java` plugin rather than applying it, and fails fast,
  with the fix, on a toolchain or Gradle daemon below Java 21.

## Errors say what to do

Each of Sterling's own errors names the setting or task at fault and what to do,
and the ones listed in [Troubleshooting](troubleshooting.md) end with a link to
their entry. Findings print one per line in a format IDEs and CI already parse:
javac's own for Error Prone and NullAway, and `path[:line] [Tool:Rule] message`
for SpotBugs and JaCoCo. Every finding also goes to a [findings
file](tools.md#the-findings-file) that coding agents and scripts can read.

## Depth before breadth

Every tool Sterling adds is another version to bump and test every month, so
making the five it has easy to adopt comes first. Checkstyle and curated extra
rules are planned only after 1.0. Sterling is for Java 21+ Gradle builds; Maven,
Android, and modules with Kotlin or Groovy sources aren't targets. It runs before
the pull request, beside a server such as SonarQube rather than in place of one.
