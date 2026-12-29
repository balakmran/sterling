# Design principles

These are the rules Sterling's releases follow, and what each one means for your
build. The [roadmap](https://github.com/balakmran/sterling/blob/main/ROADMAP.md)
records the decisions behind them.

## One gate, one profile

`stlCheck` is the task that tells you whether a change is ready, and it works
the same way on a laptop, in a pre-push hook, and in CI. It's also the only task
Sterling attaches to `check`. The tools never attach themselves, so
`./gradlew build` runs each check once.

The [profile](configuration.md#profile) (`LENIENT`, `STANDARD`, or `STRICT`)
sets the defaults for all five tools. You can still change any setting
individually, and your value always overrides the profile.

## Versions tested together

Each release pins every tool version, and its functional tests have to pass on
Gradle 9.0 and the latest release, with Java 21 and 25, before it ships. You
upgrade one version instead of five that may not work together.

Some tool upgrades can fail a build with no code changes, for example when Error
Prone adds a check or google-java-format changes how it formats. Those upgrades
ship in minor releases, and [Upgrading](upgrading.md) explains what may start to
fail. Patch releases don't change findings. If you need a newer tool sooner, you
can [pin a different version](tools.md#using-a-different-tool-version).

## New checks start off

A noisy check costs more in suppressions than it finds in bugs. New tools and
checks stay off in `STANDARD` until they have run on real services without
raising too many false alarms. Two examples:

- `nullAway.requireExplicitNullMarking` is off in every profile, including
  `STRICT`, because turning it on fails any build that has a package without
  `@NullMarked`.
- NullAway's `AcknowledgeRestrictiveAnnotations` is off in `LENIENT` and
  `STANDARD`. On one codebase with 239 marked packages, 18 of its 19 findings
  were false alarms.

## Adopt it in steps

Most teams give up on quality tooling when they see the first list of findings
or the size of the reformat diff. Sterling lets you adopt it incrementally:

- Reformat everything in [one commit](adopting.md#reformat-once) that
  `git blame` skips, or use [a ratchet](adopting.md#ratchet) to format only the
  files a change touches.
- Start with `LENIENT`, which reports Error Prone errors without failing the
  build.
- Add NullAway [one `@NullMarked` package at a
  time](nullaway.md#tracking-progress).
- [Gate only new code](adopting.md#gate-only-new-code), so findings in the code
  you have are reported but only those in code you change fail.
- Record the SpotBugs findings you already have in a
  [baseline](spotbugs.md#spotbugs-baseline).
- Apply the [coverage thresholds to new code](coverage.md#new-code-coverage)
  only.

## Change or verify, never both

A task either changes your sources or checks them. `stlFmt` and `stlFix` change
them, while `stlCheck` and the tasks it runs only read them. That way a CI run
can't quietly rewrite the code it's checking. `stlFix` also refuses to run in
the same build as the gate.

## The gate is deterministic

`stlCheck` doesn't depend on the network, the clock, or any file the build
writes back into the repository, so running it twice on the same commit gives
the same result. The only input from outside the sources is a git reference you
set yourself, such as `format.ratchetFrom` or `newCodeFrom`.

This is why the gate doesn't check dependencies for known vulnerabilities. An
advisory published overnight would fail a build with no code changes. Instead,
you can [ask the agent plugin](vulnerabilities.md) to bump vulnerable
dependencies, and it uses the gate to test each bump.

## Wrap the tools, don't replace them

Sterling applies the existing Gradle plugins for these tools (Spotless,
`net.ltgt.errorprone`, SpotBugs, and JaCoCo) and adds `stl*` tasks that depend
on theirs. The original task names still work, and so do configuration blocks
such as `spotbugs { }` and `options.errorprone`.

If a healthy plugin or an upstream feature already does the job, as with the
Spotless ratchet or Error Prone patching, Sterling exposes it instead of
building another one. If you outgrow Sterling, [Sterling in plain
Gradle](plain-gradle.md) has the same setup as build scripts you can copy.

## Work with Gradle, not around it

Every task works with the configuration cache. Nothing uses `afterEvaluate`, so
you can put the `sterling { }` block anywhere in the build script. When you turn
a tool off, Gradle doesn't resolve or download its jars.

Sterling reacts to the `java` plugin instead of applying it. If the toolchain or
the Gradle daemon is older than Java 21, the build fails early and the message
explains how to fix it.

## Errors tell you how to fix them

When Sterling reports an error, the message tells you which setting or task
caused it and what to do next. Errors that are covered in
[Troubleshooting](troubleshooting.md) end with a link to their entry.

Findings are printed one per line in formats that IDEs and CI can already parse.
Error Prone and NullAway use the javac format, and SpotBugs and JaCoCo use
`path[:line] [Tool:Rule] message`. Every finding also goes to a [findings
file](tools.md#the-findings-file) for coding agents and scripts.

## Improve the current tools before adding more

Every tool Sterling adds is another version to bump and test each month, so the
priority is making the current five easy to adopt. Checkstyle and a curated set
of extra rules wait until adopters ask for them, and start off by default.

Sterling is for Java 21+ Gradle builds. Maven, Android, and modules with Kotlin
or Groovy sources aren't targets. It runs before the pull request, and it's
meant to be used alongside a server such as SonarQube, not as a replacement.
