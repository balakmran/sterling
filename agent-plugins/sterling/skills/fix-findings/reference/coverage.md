# Coverage below the threshold

Coverage findings are the `JaCoCo` ones in the module's findings file, with
`rule` the counter, `INSTRUCTION` or `BRANCH`, and `task` the task that
verified it:

- a total, with no `file`, per counter below its threshold, such as
  `instruction: 52.3% (below minimum 80%)`
- up to ten files with the most missed, with a `file` and no `line`, such as
  `12 of 40 instructions missed`. A file whose source wasn't found has no
  `file`, and its message starts with the package path
- a finding with no `rule`, when coverage couldn't be measured: no test ran,
  there's no report, or git can't find `coverage.newCodeFrom`. The message
  says what to do; tests are the fix only for the first

Compare the totals with `coverage.instruction` and `coverage.branch` from
`stlInfo --json`; each module has its own thresholds. Coverage counts every
`Test` task, such as `integrationTest`, and leaves out generated classes and
the Spring Boot main class.

- With `coverage.newCodeFrom` set (`stlInfo --json` shows `coverage.newCodeFrom`
  as a reference rather than `null`), the thresholds apply only to the lines
  changed since the merge base with it, and the findings come from
  `stlCovNewCode`: each uncovered changed line, with its `file` and `line`,
  `new line not covered` (`INSTRUCTION`) or `new line: 1 of 2 branches missed`
  (`BRANCH`), all of them, where the console prints 50. Write tests that run
  exactly those lines: a `BRANCH` line needs a test for each side of the
  condition. Don't touch the code around them.
- With `coverage.instructionFloor` set too (a number rather than `null` in
  `stlInfo --json`), the whole project's instruction coverage must also reach
  it, even when no line changed. Below it, `stlCovNewCode` adds a finding
  `Whole project: instruction 48.2% (...; below floor 55%)` and the ten files
  with the most missed instructions: write tests for those as well, most
  missed first, until it reaches the floor.
- Write tests for the listed files, most missed first. Test behaviour:
  public methods, both sides of each branch, the error paths. A test that runs
  code without asserting anything is not a fix.
- Each test must fail if the code it covers is wrong: assert the exact result,
  not `isNotNull()` or that nothing was thrown. Before moving on, name the bug
  each new test would catch, such as a flipped condition or a wrong boundary.
- Mock only what the test can't run, such as a remote service or the clock, never
  the class under test. Don't reach into private methods for the percentage.
- When a test shows that the code itself is wrong, don't assert the wrong result
  to make it pass. Report it, as a behaviour change is the user's decision.
- Put tests beside the existing ones, in the same style and framework, but don't
  copy a weak one's lack of assertions.
- Re-measure with `java scripts/Outcomes.java stlCov` after each batch; stop when it
  succeeds. Don't write more than needed.
- Never lower `coverage.instruction`, `coverage.branch` or
  `coverage.instructionFloor`, never add a
  `coverage.excludes` entry, never annotate code `@Generated`, and never delete
  code to raise the percentage. If a class can't be tested without a design
  change, report it.
- When a branch percentage can't be reached because the module has no
  branches, say so; that is a settings decision.
