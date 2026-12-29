# Sterling settings in an adoption

Every setting below exists in Sterling's DSL (`sterling { }`). Detection and
`stlInfo --json` tell you whether one applies.

| Setting | When to set it |
|---|---|
| `format.style` | `GOOGLE` is the default and needs no line. `AOSP` when the user chooses it: `import dev.balakmran.sterling.FormatSettings`, then `sterling { format { style = FormatSettings.Style.AOSP } }`. Commit 1, before the reformat |
| `format.ratchetFrom` | Only when the user picks it instead of the reformat commit: `sterling { format { ratchetFrom = "origin/main" } }`. The reference must exist locally; CI needs `fetch-depth: 0`. Say so in the report |
| `errorProne.disable(...)`, `errorProne.warn(...)`, `errorProne.error(...)` | Move the project's own check severities; never disable or demote a check to make a build pass |
| `errorProne.newCodeFrom`, `spotbugs.newCodeFrom` | Only when the user picks them for a project with findings too many to fix up front (commit 7): `sterling { errorProne { newCodeFrom = "origin/main" } }`, and the same in `spotbugs { }`. Only findings on lines changed since the merge base fail; NullAway follows `errorProne`. The reference must exist locally; CI needs `fetch-depth: 0`. No effect on compile findings at `LENIENT`. The `sterling.newCodeFrom` Gradle property sets both, and coverage's |
| `nullAway.jspecifyMode` | Only to keep a mode the project already had on |
| `spotbugs.effort`, `spotbugs.reportLevel`, `spotbugs.excludeFilter` | Move the project's own SpotBugs settings here (see `duplicate-config.md`). They take Sterling's types: `import dev.balakmran.sterling.SpotbugsSettings`, then `SpotbugsSettings.Effort.MAX` and `SpotbugsSettings.Confidence.LOW`, in place of the `com.github.spotbugs.snom` enums |
| `spotbugs.baselineFile` | Only when the user agrees to baseline SpotBugs's existing findings (commit 7): `sterling { spotbugs { baselineFile = file("config/spotbugs/baseline.xml") } }`, in the module's own build script. `stlBugsBaseline` writes the file |
| `coverage.instruction`, `coverage.branch` | From the measurement, per module, in that module's build script, unless the user chose `coverage.newCodeFrom` |
| `coverage.newCodeFrom` | Only when the user picks it for a module below the thresholds: `sterling { coverage { newCodeFrom = "origin/main" } }`. The thresholds then apply to the lines changed since the merge base; leave them at the profile's values. The reference must exist locally; CI needs `fetch-depth: 0`. `format.ratchetFrom` doesn't set it |
| `coverage.instructionFloor` | Only with `coverage.newCodeFrom`, and only when the user picks it: the measured instruction percent, rounded down, in the same `coverage { }` block, so deleting tests can't lower the overall figure. Never above the measurement |
| `coverage.testTasks` | Leave unset: every `Test` task counts, so an `integrationTest` suite is in the measurement. Set it only if the project's old coverage deliberately counted fewer |
| `coverage.excludes` | Moves the project's existing excludes. Don't add one for the Spring Boot main class or for generated sources: Sterling leaves both out |

## What Sterling does without a setting

- **Spring Boot:** with `org.springframework.boot` applied, the application's
  main class is left out of coverage. Remove an exclude for it (`Application*`).
- **Generated sources:** classes compiled from directories under
  `build/generate*` and from annotation processors (OpenAPI, MapStruct) are
  left out of coverage and SpotBugs, and not formatted. Remove excludes for
  them.
- **NullAway:** `OnlyNullMarked`, `CheckContracts` and
  `HandleTestAssertionLibraries` are set on every compilation. Remove the
  project's own copies, and `CustomContractAnnotations`, which is redundant:
  NullAway honours any annotation named `Contract`.
- **Lombok:** detected and reported. Nothing to configure; keep Lombok's
  default `@lombok.Generated` annotations on.
- **Tool versions:** a project pin of Error Prone, NullAway, JSpecify, SpotBugs
  or JaCoCo that is not newer than Sterling's is removed; a newer one is kept
  and reported.
