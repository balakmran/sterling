# SpotBugs

- **Task:** `stlBugs`, which runs `spotbugsMain` on the main classes
- **Version:** SpotBugs 4.10.5, [or another you
  choose](tools.md#using-a-different-tool-version)
- **Profiles:** off in `LENIENT`. `STANDARD` reports medium- and high-confidence
  findings, and `STRICT` also analyzes at maximum effort
- **Fixes:** no automatic fixes. A [baseline](#spotbugs-baseline) accepts the
  findings a codebase already has
- **Report:** `build/reports/spotbugs/main.html`, `main.xml`, and `main.sarif`,
  and the [findings file](tools.md#the-findings-file)
- **Turn off:** `sterling { spotbugs { enabled = false } }`

`stlBugs` analyzes the main classes, not tests, and writes HTML, XML, and SARIF
reports under `build/reports/spotbugs`.

## Default exclusions

Sterling's default exclude filter skips three patterns that Java records and
ordinary Spring constructor injection trigger:

| Pattern | Why Sterling excludes it |
|---|---|
| `EI_EXPOSE_REP` | Returning a mutable field or collection injected by Spring or stored in a record |
| `EI_EXPOSE_REP2` | Storing a mutable constructor or setter argument such as an injected dependency |
| `CT_CONSTRUCTOR_THROW` | Throwing from a constructor, which only matters for finalizer attacks |

It also skips every class compiled from generated sources. Those are sources
under `build/generate*`, such as the output of OpenAPI generators, and the
output of annotation processors such as MapStruct. SpotBugs doesn't analyze
Spring AOT classes at all.

## Custom exclusions

`spotbugs.excludeFilter` adds your exclusions to Sterling's. For example, you
can exclude generated code that lives somewhere else:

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
> SpotBugs runs in a reusable Gradle worker JVM, with two JVM arguments from
> Sterling:
>
> - `-Djava.awt.headless=true` stops it from showing a Dock icon and stealing
>   focus on macOS.
> - `-XX:CICompilerCount=3` keeps Java's compiler threads from taking CPU time
>   from tests that run at the same time. Without it, SpotBugs uses more than
>   twice the CPU time on a small service on a machine with many cores, and
>   doesn't finish any sooner.
>
> Sterling reuses up to 4 SpotBugs worker JVMs across modules in a build so
> high-core machines don't oversubscribe the CPU with too many SpotBugs JVMs
> and leave cores free for compilation and tests. SpotBugs starts a new process
> for each module instead, without that limit, when you add SpotBugs plugins or
> `extraArgs`, or set its heap with a flag other than `-Xmx`, such as
> `-XX:MaxRAMPercentage`, in `jvmArgs`, `JAVA_TOOL_OPTIONS` or
> `JDK_JAVA_OPTIONS`. Setting
> `spotbugs { jvmArgs = ... }` replaces both arguments, so add them to your list
> if you want to keep them.

## Gating new code only

In code that already has findings, set `spotbugs.newCodeFrom` to a git
reference. `stlBugs` then fails only on findings on the code you changed, and
needs no [baseline](#spotbugs-baseline):

```kotlin title="build.gradle.kts"
sterling {
    spotbugs {
        newCodeFrom = "origin/main"
    }
}
```

SpotBugs places each finding in one of these ways, and the first one it has
decides whether the finding is on new code:

1. **Lines:** one of the finding's lines changed, not only the line printed.
2. **Method:** a line of its method changed.
3. **Class:** any line of its class changed. Findings on a field end up here,
   because class files don't record a field's line. A change elsewhere in the
   class can therefore bring back an old finding on a field.

A line just before or after one you deleted counts as changed. Findings
elsewhere are reported as warnings.

`spotbugsMain` then writes its reports without failing. `stlBugsNewCode`, which
`stlBugs` runs after it, prints the new findings and fails. If SpotBugs itself
fails, or can't write a report, `spotbugsMain` still does too.

A finding whose source file can't be found counts as new, because nothing shows
its age. That includes a Kotlin file kept outside the directory of its package.

> [!WARNING]
> A change can cause a finding on a line it didn't touch, and that finding
> doesn't fail the build.

A baseline still works with this setting: findings in it never count, even on
lines you changed. The reference needs the same git history as [new-code
coverage](coverage.md#new-code-coverage) does.

## SpotBugs baseline

`spotbugs.baselineFile` points to a file of known SpotBugs findings. `stlBugs`
then fails only on findings that aren't in the file. The known ones don't appear
in the console summary, the reports, or the [findings
file](tools.md#the-findings-file).

Use a baseline when you adopt SpotBugs on a codebase with many findings. Set the
file, then run `stlBugsBaseline` to write it:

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

`stlBugsBaseline` runs SpotBugs on the main classes with the project's settings,
but without the baseline, and writes every finding to the file. That includes
new findings, which it accepts, and leaves out the ones you've fixed. Run it
again after you fix findings, or when you want to accept new ones, and it logs
how many it wrote. Before that line, you may see
`SpotBugs ended with exit code 1`, which means SpotBugs found something. Exit
code 3 means it also couldn't find some classes the code uses. Neither fails the
task.

The baseline uses SpotBugs' XML report format, with only the findings. It's
sorted and has no timestamps or absolute paths, so a refresh changes it only
where a finding changed or moved.

- **No findings:** the task writes an empty baseline, because `spotbugsMain`
  fails if `baselineFile` doesn't exist. That failure is how you find out about
  a mistyped path.
- **No main classes:** the task writes nothing, because `spotbugsMain` has
  nothing to analyze and doesn't read the file. When the module gets its first
  classes, `spotbugsMain` fails on the missing file until you run
  `./gradlew :<module>:stlBugsBaseline` (the error shows the path from the
  root). You can ignore this in a project that never has classes, such as the
  root of a multi-module build.
- **In the gate:** `stlCheck` never runs `stlBugsBaseline`, because it edits a
  project file, and the task is never up to date. To check a new baseline in one
  build, run `./gradlew stlBugsBaseline stlBugs`. The task is skipped when
  `spotbugs.enabled = false` and in modules without `java`.

> [!WARNING]
> Don't copy `build/reports/spotbugs/main.xml` over the baseline file. With
> `baselineFile` set, a run reports only the new findings, so you would lose
> every known finding from the baseline.

### Matching and multi-module builds

In a multi-module build, set `baselineFile` once in the convention plugin (see
[Adopting Sterling](adopting.md)) and run `./gradlew stlBugsBaseline` from the
root. Each module gets a `config/spotbugs/baseline.xml` in its directory. The
file is empty if the module has classes but no findings, and a module without
classes doesn't get one.

If only some modules set `spotbugs.baselineFile`, run
`./gradlew :<module>:stlBugsBaseline` for those modules instead of running it
from the root. Without the setting, the task fails before anything compiles and
tells you what to set.

SpotBugs matches findings by pattern, class, method and signature, and field. It
doesn't use line numbers, so edits above a known finding don't bring it back.
These changes can affect what the baseline hides:

- A known finding comes back if you rename or move its class, method, or field,
  or change the method's signature.
- SpotBugs reports repeats of one pattern in one method as a single finding, so
  a second one added to a baselined method stays hidden.
- A SpotBugs upgrade that changes what a detector records can bring known
  findings back, so review it like any other change in findings.
