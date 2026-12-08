# SpotBugs

`stlSec` analyses the main classes, not tests, and writes HTML, XML and SARIF
reports under `build/reports/spotbugs`. Sterling's default exclude filter
skips three patterns that Spring constructor injection and records trigger
in ordinary code: `EI_EXPOSE_REP`, `EI_EXPOSE_REP2` and `CT_CONSTRUCTOR_THROW`.

It also skips every class compiled from generated sources: those in source
directories under `build/generate*` (OpenAPI generators and the like) and
annotation processors' output (MapStruct and others). Spring AOT's classes
aren't analysed at all.

`spotbugs.excludeFilter` adds your own exclusions to Sterling's, for example
for generated code that lives somewhere else:

```xml
<FindBugsFilter>
  <Match>
    <Package name="~com\.example\.api\.generated(\..*)?"/>
  </Match>
</FindBugsFilter>
```

SpotBugs runs in its own Java process, started with `-Djava.awt.headless=true` so
that on macOS it doesn't show a Dock icon and take focus from the window you're
typing in. Setting `spotbugs { jvmArgs = ... }` replaces that default: add the flag
to your list to keep it.

## SpotBugs baseline

`spotbugs.baselineFile` points at a file of known SpotBugs findings: `stlSec`
fails only on findings that aren't in it, and the console summary, the reports
and the [findings file](tools.md#the-findings-file) leave the known ones out.
Take one when you adopt SpotBugs on a codebase with many findings. Set the
file, then let `stlSecBaseline` write it:

```kotlin
sterling {
    spotbugs { baselineFile = file("config/spotbugs/baseline.xml") }
}
```

```bash
./gradlew stlSecBaseline
```

Commit the file, then fix findings and shrink it over time. A few things to
know:

- `stlSecBaseline` runs SpotBugs on the main classes with the project's
  settings but without the baseline, and writes every finding to it: the known
  ones still there, and the new ones, which it accepts. Findings fixed since
  drop out. Run it again after fixing findings, or to accept new ones on
  purpose. It logs how many it wrote. With none it writes an empty baseline,
  because `spotbugsMain` fails on a `baselineFile` that doesn't exist; that
  failure is what catches a mistyped path. In a module with no main classes
  it writes nothing, since `spotbugsMain` has nothing to analyse and doesn't
  read the file. Once that module has classes, `spotbugsMain` fails on the
  missing file until you run `stlSecBaseline` there. The message names the
  baseline's path from the root, so `./gradlew :<module>:stlSecBaseline`
  writes that one alone. A project that never has classes of its own, such as
  the root of a multi-module build, can ignore it.
- The file is sorted and holds no timestamps or absolute paths, so a refresh
  changes it only where a finding changed or moved. It's SpotBugs' XML report
  format, kept to the findings.
- It changes a file in the project, so `stlCheck` never runs it and it never
  counts as up to date. In one build, `spotbugsMain` runs after it:
  `./gradlew stlSecBaseline stlSec` checks the new baseline. With
  `spotbugs.enabled = false`, or in a module without `java`, it's skipped.
- Without `spotbugs.baselineFile` it fails at once, before anything compiles,
  naming the setting. Each module has its own baseline: from the root, a bare
  `./gradlew stlSecBaseline` fails in every module without one, so run
  `./gradlew :<module>:stlSecBaseline` for the modules that need one.
- In a multi-module build, set it once in the convention plugin (see
  [Adopting Sterling](adopting.md)) and run `./gradlew stlSecBaseline` from the
  root: each module gets `config/spotbugs/baseline.xml` in its own directory,
  empty in a module with classes and no findings, and none in a module
  without classes.
- Findings are matched by what they are (the pattern, the class, the method
  and its signature, the field), not by line number, so edits above a known
  finding don't bring it back. Renaming or moving the class, method or field,
  or changing the method's signature, does.
- SpotBugs reports repeats of one pattern in one method as a single finding,
  so a second one added to a baselined method stays hidden.
- Don't copy `build/reports/spotbugs/main.xml` over it: a run with the
  baseline set reports only the new findings, so the copy would drop the known
  ones.
- A SpotBugs upgrade that changes what a detector records can bring known
  findings back, so a bump is reviewed like any other change in findings.
