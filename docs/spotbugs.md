# SpotBugs

- **Task:** `stlBugs`, which runs `spotbugsMain` on the main classes
- **Version:** SpotBugs 4.10.5, [or another you
  choose](tools.md#using-a-different-tool-version)
- **Profiles:** off in `LENIENT`. `STANDARD` reports medium- and high-confidence
  findings, and `STRICT` also analyses at maximum effort
- **Fixes:** none automatic: a [baseline](#spotbugs-baseline) accepts the
  findings a codebase already has
- **Report:** `build/reports/spotbugs/main.html`, `main.xml` and `main.sarif`,
  and the [findings file](tools.md#the-findings-file)
- **Turn off:** `sterling { spotbugs { enabled = false } }`

`stlBugs` analyses the main classes, not tests, and writes HTML, XML and SARIF
reports under `build/reports/spotbugs`.

## Default exclusions

Sterling's default exclude filter skips three patterns that ordinary Spring
constructor injection and Java records trigger:

| Pattern | Why Sterling excludes it |
|---|---|
| `EI_EXPOSE_REP` | Returning a mutable field or collection injected by Spring or stored in a record |
| `EI_EXPOSE_REP2` | Storing a mutable constructor or setter argument such as an injected dependency |
| `CT_CONSTRUCTOR_THROW` | Throwing from a constructor, which only matters for finalizer attacks |

It also skips every class compiled from generated sources: those in source
directories under `build/generate*` (OpenAPI generators and the like) and
annotation processors' output (MapStruct and others). Spring AOT's classes
aren't analysed at all.

## Custom exclusions

`spotbugs.excludeFilter` adds your own exclusions to Sterling's, for example
for generated code that lives somewhere else:

```kotlin title="build.gradle.kts"
sterling {
    spotbugs {
        excludeFilter = file("config/spotbugs-exclude.xml")
    }
}
```

```xml title="config/spotbugs-exclude.xml"
<FindBugsFilter>
  <Match>
    <Package name="~com\.example\.api\.generated(\..*)?"/>
  </Match>
</FindBugsFilter>
```

> [!TIP]
> SpotBugs runs in its own Java process, with two JVM arguments from Sterling:
>
> - `-Djava.awt.headless=true`, so that on macOS it doesn't show a Dock icon and steal
>   focus from the window you're typing in.
> - `-XX:CICompilerCount=3`, so that Java's compiler threads leave CPU time to the tests
>   running beside it. Without it, a machine with many cores spends more than twice the
>   CPU time on a small service, and finishes no sooner.
>
> Setting `spotbugs { jvmArgs = ... }` replaces both: add them to your list to keep them.

## SpotBugs baseline

`spotbugs.baselineFile` points at a file of known SpotBugs findings: `stlBugs`
fails only on findings that aren't in it, and the console summary, the reports
and the [findings file](tools.md#the-findings-file) leave the known ones out.

Take one when you adopt SpotBugs on a codebase with many findings. Set the
file, then let `stlBugsBaseline` write it:

```kotlin title="build.gradle.kts"
sterling {
    spotbugs {
        baselineFile = file("config/spotbugs/baseline.xml")
    }
}
```

```bash
./gradlew stlBugsBaseline
```

Commit the file, then fix findings and shrink it over time.

### Refreshing and empty modules

- **What it writes:** `stlBugsBaseline` runs SpotBugs on the main classes with
  the project's settings but without the baseline, and writes every finding to
  it: known findings still present, and new ones, which it accepts. Fixed
  findings drop out. Run it again after fixing findings, or to accept new ones
  on purpose; it logs how many it wrote. `SpotBugs ended with exit code 1`
  before that line means SpotBugs found something, and 3 that it also couldn't
  find some classes the code uses. Neither fails the task.
- **File format:** the baseline is sorted and holds no timestamps or absolute
  paths, so a refresh changes it only where a finding changed or moved. It's
  SpotBugs' XML report format, kept to the findings.
- **Empty baselines:** with no findings it writes an empty baseline, because
  `spotbugsMain` fails on a `baselineFile` that doesn't exist; that failure is
  what catches a mistyped path.
- **Modules with no classes:** `stlBugsBaseline` writes nothing when a module has
  no main classes, since `spotbugsMain` has nothing to analyse and doesn't read
  the file. Once that module gets classes, `spotbugsMain` fails on the missing
  file until you run `./gradlew :<module>:stlBugsBaseline` (the error names the
  path from the root). A project that never has classes, such as the root of a
  multi-module build, can ignore it.
- **Never run by `stlCheck`:** `stlBugsBaseline` edits a project file, so
  `stlCheck` never runs it and it never counts as up to date. Run
  `./gradlew stlBugsBaseline stlBugs` to check the new baseline in one build. With
  `spotbugs.enabled = false`, or in a module without `java`, it's skipped.

> [!WARNING]
> Don't copy `build/reports/spotbugs/main.xml` over the baseline file: a run
> with `baselineFile` set reports only the new findings, so copying it would
> drop every known finding from the baseline.

### Matching and multi-module builds

- **Per-module runs:** without `spotbugs.baselineFile`, `stlBugsBaseline` fails
  at once before anything compiles, naming the setting. In a multi-module build
  where only some modules configure it, run `./gradlew :<module>:stlBugsBaseline`
  for those modules instead of running it from the root.
- **Convention plugins:** set `baselineFile` once in the convention plugin (see
  [Adopting Sterling](adopting.md)) and run `./gradlew stlBugsBaseline` from the
  root: each module gets `config/spotbugs/baseline.xml` in its own directory,
  empty in a module with classes and no findings, and absent in a module
  without classes.
- **How findings match:** findings are matched by pattern, class, method and
  its signature, and field, not by line number, so edits above a known finding
  don't bring it back. Renaming or moving the class, method or field, or
  changing the method's signature, does.
- **Repeated patterns in one method:** SpotBugs reports repeats of one pattern
  in one method as a single finding, so a second one added to a baselined
  method stays hidden.
- **SpotBugs upgrades:** a SpotBugs bump that changes what a detector records
  can bring known findings back, so review a bump like any other change in
  findings.
