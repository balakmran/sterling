# Coverage below the threshold

`findings.sh` prints a `total` line per module (instruction and branch
percentages) and up to ten `class` lines with the most missed instructions.
Compare the totals with `coverage.instruction` and `coverage.branch` from
`stlInfo --json`; each module has its own thresholds. Coverage counts every
`Test` task, such as `integrationTest`, and leaves out generated classes and
the Spring Boot main class.

- With `coverage.newCodeFrom` set (`stlInfo --json` shows `coverage.newCodeFrom`
  as a reference rather than `null`), the thresholds apply only to the lines
  changed since the merge base with it, and `findings.sh` prints each uncovered
  one as `{"kind":"newLine","file":..,"line":..,"counter":"INSTRUCTION"|"BRANCH"}`.
  It still prints the `total` and `class` lines, which measure the whole
  project: work from the `newLine` ones. Write tests that run exactly those
  lines: a `BRANCH` line needs a test for each side of the condition. Don't
  touch the code around them.
- With `coverage.instructionFloor` set too (a number rather than `null` in
  `stlInfo --json`), the whole project's instruction coverage must also reach
  it, even when no line changed: `stlCovNewCode` prints `Whole project:
  instruction 48.2% (...; below floor 55%)`. When the `total` line's
  instruction percentage is below the floor, write tests for the `class` lines
  as well, most missed first, until it reaches the floor.
- Write tests for the listed classes, most missed first. Test behaviour:
  public methods, both sides of each branch, the error paths. A test that runs
  code without asserting anything is not a fix.
- Put tests beside the existing ones, in the same style and framework.
- Re-measure with `scripts/outcomes.sh stlCov` after each batch; stop when it
  succeeds. Don't write more than needed.
- Never lower `coverage.instruction`, `coverage.branch` or
  `coverage.instructionFloor`, never add a
  `coverage.excludes` entry, never annotate code `@Generated`, and never delete
  code to raise the percentage. If a class can't be tested without a design
  change, report it.
- When a branch percentage can't be reached because the module has no
  branches, say so; that is a settings decision.
