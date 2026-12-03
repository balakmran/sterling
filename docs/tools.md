# The tools

## Pinned tool versions

Sterling configures these versions of each tool:

| Tool | Version |
|---|---|
| google-java-format | 2.0.0 |
| Spotless | 8.12.0 |
| Error Prone | 2.53.0 |
| NullAway | 0.14.4 |
| JSpecify | 1.0.1 |
| SpotBugs | 4.10.5 |
| JaCoCo | 0.8.16 |

Spotless is the Gradle plugin that runs google-java-format. It's on the
build script classpath rather than downloaded, so a build that also asks
for a newer Spotless gets that one: Gradle picks the higher version.

## Using a different tool version

Every tool except google-java-format can be moved to another version than
Sterling pins, newer or older. This is supported: Sterling then leaves its
own version out, and `stlInfo` marks the tool's version
`(project override)`.

| Tool | How |
|---|---|
| Error Prone | `errorprone("com.google.errorprone:error_prone_core:<version>")` in `dependencies { }` |
| NullAway | `errorprone("com.uber.nullaway:nullaway:<version>")` |
| JSpecify | `compileOnly("org.jspecify:jspecify:<version>")` |
| SpotBugs | `spotbugs { toolVersion = "<version>" }` |
| JaCoCo | `jacoco { toolVersion = "<version>" }` |

A dependency declared without a version, as from a platform, shows as
`managed (project override)`. google-java-format can't be overridden: it's
the one tool whose upgrade rewrites code, and its pin is what makes
`stlFmtCheck` agree on every machine.

Remove an override once Sterling pins that version or a later one; the
release notes of a Sterling release that raises a tool say so.

## What an upgrade can change

Sterling's version number says whether upgrading it can fail a build that
changed nothing:

- **Minor release** (0.1.x to 0.2.0): may raise Error Prone, NullAway,
  SpotBugs or google-java-format. A new Error Prone or NullAway can add
  checks, a new SpotBugs can find more, and a new google-java-format can
  reformat code. The changelog says what may newly fail. Before 1.0, a minor
  release may also change a setting or a profile default.
- **Patch release** (0.1.0 to 0.1.1): fixes, and bumps that can't change
  findings, such as JSpecify or JaCoCo.

Pin Sterling's version, and take minor releases on purpose: in their own
pull request, with `stlFmt` run and any new findings fixed or disabled. Each
release's changes are in [Upgrading Sterling](upgrading.md).

## Formatting

`stlFmt` and `stlFmtCheck` cover every source set. Sources under any
`build/generated` directory (OpenAPI generators, annotation processors,
Spring AOT) are left alone, and with Spring Boot's AOT plugin the `aot` and
`aotTest` source sets are left out (see [Spring Boot AOT](#spring-boot-aot)).
Each file keeps the line endings it has; enforce those with `.gitattributes`
or Spotless's own `lineEndings` setting.

Sterling formats as google-java-format does, which is the Google Java Style
Guide's layout. For annotations that means declaration annotations one per
line before the declaration, and a lone field annotation on the field's line
(§4.8.5). Spotless's `formatAnnotations()` step is off: it picks type-use
annotations by name rather than by `@Target`, and joined stacked Bean
Validation annotations onto lines past the 100-column limit. Set
`format.formatAnnotations = true` to turn it back on; files formatted without
it then fail `stlFmtCheck` until `stlFmt` runs.

`format.style = FormatSettings.Style.AOSP` runs the same google-java-format
with 4-space indentation instead of 2, for a codebase that already indents
by 4 (see [Reformatting](adopting.md#reformatting-and-first-findings)).

## Error Prone

Error Prone runs inside every Java compilation. Error-level findings fail it
unless `errorsAsWarnings` is on, as it is in `LENIENT`, where they print as
warnings and javac's cap of 100 printed warnings is raised to 10,000.
Warnings fail it only with `warningsAsErrors`; the two settings together are
rejected while Error Prone is on. Sources under
`build/generated` are skipped entirely, and warnings in code annotated
`@Generated` are ignored. `stlLint` compiles every source set, except Spring
Boot's AOT ones (see [Spring Boot AOT](#spring-boot-aot)).

### Generated code outside build/generated

Error Prone skips only sources under `build/generated`, so code a generator
writes anywhere else is checked like your own. That matters most with
[`requireExplicitNullMarking`](#locking-main-with-requireexplicitnullmarking),
which fails on every generated class that isn't marked. OpenAPI Generator's
Gradle plugin writes to `build/generate-resources/main` by default; point it
under `build/generated`:

```kotlin
openApiGenerate {
    outputDir.set(layout.buildDirectory.dir("generated/openapi"))
}
```

Do the same in any task of type `GenerateTask` you register yourself. Formatting,
SpotBugs and coverage then leave that code alone too. Annotation processors,
such as MapStruct, already write to `build/generated`.

### Spring Boot AOT

With the `org.springframework.boot.aot` plugin applied, `stlLint` and `stlFix`
compile every source set but `aot` and `aotTest`, and `stlFmt` and
`stlFmtCheck` format every source set but those two. None of the four runs
`processAot` or `processTestAot`, which refresh the application context and
can fail where it needs configuration that only the running app supplies.
Error Prone skips the generated AOT sources anyway: they sit under
`build/generated`. Sterling picks the source sets by name once the task graph
is built, so the plugin can be applied before or after Sterling.

`compileAotJava`, `compileAotTestJava` and `nativeCompile` still compile them
when a build asks for them, and pass under `STRICT`.

Spotless's default target reaches `processAot` through the generated source
directory, so on these projects Sterling sets the Java target to the other
source sets' sources, and a hand-written `src/aot/java` isn't formatted. A
`target(...)` in your build script's `spotless { java { } }` still wins, since
Spotless runs those actions in order and Sterling's comes first; leave the AOT
source directories out of it, or `stlFmt` runs `processAot` again. Only a target
set before Sterling is applied, as in a convention plugin, is replaced.

### Fixing with stlFix

`stlFix` applies Error Prone's own fixes to your sources, then runs `stlFmt`.
It compiles every source set with Error Prone in patch mode (Spring Boot's AOT
ones aside), so it rewrites the files in place, and it's never up to date and
never taken from the build cache. It fixes the checks in `errorProne.patchChecks`:

| Check | What it fixes |
|---|---|
| `AnnotationPosition` | Puts a type-use annotation such as JSpecify's `@Nullable` after the modifiers, directly before the type: `private @Nullable String note;` (Google Java Style §4.8.5.1) |
| `MissingOverride` | Adds `@Override` |
| `UnnecessaryParentheses` | Removes parentheses around simple expressions, as in `(x)` |
| `OperatorPrecedence` | Adds parentheses where `&&`/`||` or shifts are mixed |
| `PatternMatchingInstanceof` | Replaces an `instanceof` and its cast with a pattern |
| `EmptyBlockTag` | Removes empty Javadoc block tags |

`stlFix` turns each of these on, as a warning, for its own run only, so
`AnnotationPosition` isn't enforced afterwards. To enforce it, add
`options.errorprone.error("AnnotationPosition")` to your `JavaCompile` tasks.
`errorProne.disable(...)` takes a check out of the run as well, and with Error
Prone off, `stlFix` only formats. It doesn't fail on findings it can't patch:
run `stlLint` afterwards to see what's left. Sources under `build/generated`
are never touched.

Not every fix keeps behaviour. Removing an unused variable can drop a side
effect, so those checks aren't in the default list. Read what a check rewrites
before adding it with `patchChecks.add("...")`, and review the diff.

`stlFix` changes sources, so it can't run in the same build as `stlCheck`,
`stlLint`, `stlSec`, `stlCov`, `stlFmtCheck` or `check`: run it, review and
commit the result, then verify.

## Null checking with NullAway

NullAway only checks packages marked `@NullMarked`, so you adopt it one package
at a time:

```java
// src/main/java/com/example/orders/package-info.java
@NullMarked
package com.example.orders;

import org.jspecify.annotations.NullMarked;
```

Inside that package, anything that may be null must be annotated `@Nullable`,
and NullAway fails compilation where such a value is used without a check.

`stlInfo` shows how far along you are: `3 of 7 main packages @NullMarked`
counts the directories under main's source directories (outside
`build/generated`) that hold Java files, and those whose `package-info.java`
carries `@NullMarked`; a `@NullMarked` module (in `module-info.java`) marks
them all. Classes marked one by one aren't counted.

A package whose `package-info.java` carries `@NullUnmarked` is counted apart,
as in `5 of 7 main packages @NullMarked, 2 @NullUnmarked`, and it wins over a
`@NullMarked` module, as it does for NullAway. To see which packages are left,
read `nullAway.packages.unmarked` in `stlInfo --json`: the sorted names of the
packages with neither annotation, which is empty once the module is
`@NullMarked`. A class in the default package, which can't have a
`package-info.java`, shows as `""`.

`nullAway.jspecifyMode` also checks nullness in generic type arguments
(`List<@Nullable String>`), arrays and varargs. It's on only in `STRICT`:
Spring calls the mode still under development and recommends turning it on as
a second step, once a codebase is clean without it, because most false
positives on generic and lambda-heavy code come from it.

Sterling adds [JSpecify](https://jspecify.dev) to every source set's compile-only
configuration (`compileOnly`, `testCompileOnly`, `integrationTestCompileOnly`,
`testFixturesCompileOnly` and so on) while NullAway is on, so the annotations work without a
dependency of your own. Spring Boot 4 apps get it through `spring-core` too.
A **library** whose public API uses these annotations should still declare
`api("org.jspecify:jspecify:1.0.1")`, so Kotlin callers and other tools see
them.

### Locking main with requireExplicitNullMarking

NullAway skips a package that isn't marked, so a new package that nobody
marks goes unchecked without a word. With
`nullAway.requireExplicitNullMarking = true`, Sterling turns on NullAway's
`RequireExplicitNullMarking` check for `main`, and an unmarked class fails
compilation with `[RequireExplicitNullMarking]`:

```kotlin
sterling {
    nullAway { requireExplicitNullMarking = true }
}
```

- **What passes.** A top-level class passes when it carries `@NullMarked` or
  `@NullUnmarked` itself, or its package's `package-info.java` does, or its
  module's `module-info.java` does. The nearest one decides, so a
  `@NullUnmarked` package inside a `@NullMarked` module passes, and NullAway
  skips it.
- **`main` only.** The check runs on `compileJava`. `test`, `integrationTest`
  and test fixtures need no `package-info.java`. Nested classes, such as
  Lombok's builders, and sources under `build/generated` aren't flagged.
- **The default package** can't have a `package-info.java`, so each class in
  it needs the annotation itself.
- **Severity.** An error, or a warning on `LENIENT`, where
  `errorsAsWarnings` is on.
- **Needs NullAway.** It does nothing while `nullAway.enabled` or
  `errorProne.enabled` is false, and `errorProne { disable("RequireExplicitNullMarking") }`
  turns it off.

It's off in every profile, because turning it on fails every class in a
package that isn't marked yet. Turn it on once `stlInfo` shows
`N of N main packages @NullMarked`, or, with some packages `@NullUnmarked` on
purpose, once `unmarked` in `stlInfo --json` is empty. `stlInfo` then adds
`explicit null marking required` to its NullAway line, and from then on a new
package needs a `package-info.java` with `@NullMarked`.

## NullAway with Spring

While NullAway is on, Sterling passes it these options on every Java
compilation:

| Option | Value | What it does |
|---|---|---|
| `NullAway:OnlyNullMarked` | `true` | Checks only `@NullMarked` code |
| `NullAway:CheckContracts` | `true` | Checks that a method's body keeps its `@Contract` when the contract ends in `!null`, such as `!null -> !null`; NullAway doesn't verify `-> fail` |
| `NullAway:HandleTestAssertionLibraries` | `true` | Treats AssertJ's and JUnit's assertions, such as `assertThat(x).isNotNull()`, as null checks |
| `NullAway:AcknowledgeRestrictiveAnnotations` | `true` | Respects an explicit `@Nullable` or `@NonNull` on code that isn't `@NullMarked`, such as a sibling package or a third-party jar |
| `NullAway:JSpecifyMode` | `true` when `nullAway.jspecifyMode` is on | See [above](#null-checking-with-nullaway) |

Spring's `CustomContractAnnotations=org.springframework.lang.Contract` isn't
needed: NullAway honours any annotation named `Contract`, so after
`Assert.notNull(x, "...")` it knows `x` isn't null, and AssertJ's own
contracts work the same way. `CheckContracts` can report findings in code
that compiled before; it reports only in `@NullMarked` code.

`AcknowledgeRestrictiveAnnotations` can add findings the same way. NullAway
treats code that isn't `@NullMarked` as unannotated, so without the option a
`@Nullable` return from a package you haven't marked yet, or from a library,
is ignored and `@NullMarked` code can dereference it. With it, that code has
to check the value first (or the other package gets marked). `STRICT` has
always had it, because JSpecify mode turns it on whatever the option says;
since 0.5.0 `LENIENT` and `STANDARD` do too, so the step to `STRICT` is smaller.

To change one of these, set it on the compilation. A project's own option
wins over Sterling's:

```kotlin
import net.ltgt.gradle.errorprone.errorprone

tasks.withType<JavaCompile>().configureEach {
    options.errorprone.option("NullAway:CheckContracts", "false")
}
```

The same turns `NullAway:AcknowledgeRestrictiveAnnotations` off, except with
`nullAway.jspecifyMode` on, where it stays on.

JSpecify mode needs javac to keep type annotations on compiled classes: JDK
22 or later, or JDK 21.0.8+ with `-XDaddTypeAnnotationsToSymbol=true`, which
the Error Prone Gradle plugin adds. Some vendors' JDK 21 builds don't
support the flag; use a JDK 22+ toolchain for `STRICT` if yours doesn't.

NullAway can't follow every Spring pattern. Spring's
[null-safety guide](https://docs.spring.io/spring-framework/reference/core/null-safety.html)
lists the known limits and how it suppresses each:

| Case | Suppression |
|---|---|
| A field set after construction, as in `InitializingBean.afterPropertiesSet()` | `@SuppressWarnings("NullAway.Init")` on the field, constructor or class |
| A path that can't happen, which NullAway's dataflow can't see | `@SuppressWarnings("NullAway") // Dataflow analysis limitation` |
| A null check outside a lambda, used inside it | `@SuppressWarnings("NullAway") // Lambda` |
| Reflection known to return non-null | `@SuppressWarnings("NullAway") // Reflection` |
| `Map.get` with a key known to be present | `@SuppressWarnings("NullAway") // Well-known map keys` |
| Overriding a method whose superclass doesn't declare nullness | `@SuppressWarnings("NullAway") // Overridden method does not define nullability`; nullness annotations aren't inherited, so repeat them on overrides |
| Nullness of a generic method's type variable | `@SuppressWarnings("NullAway")`, see [NullAway#1075](https://github.com/uber/NullAway/issues/1075) |

Arrays need the annotation in the right place: `@Nullable Object[]` allows
null elements, `Object @Nullable []` a null array, and both together allow
both. NullAway checks array elements only in JSpecify mode. For a nested or
qualified type, the annotation goes after the last dot:
`Cache.@Nullable ValueWrapper`.

## SpotBugs

`stlSec` analyses the main classes, not tests, and writes HTML, XML and SARIF
reports under `build/reports/spotbugs`. Sterling's default exclude filter
skips three patterns that Spring constructor injection and records trigger
in ordinary code: `EI_EXPOSE_REP`, `EI_EXPOSE_REP2` and `CT_CONSTRUCTOR_THROW`.

It also skips every class compiled from generated sources: those in source
directories under `build/generated` (OpenAPI generators and the like) and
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

### SpotBugs baseline

`spotbugs.baselineFile` points at a SpotBugs XML report whose findings are
known: `stlSec` fails only on findings that aren't in it, and the console
summary and reports leave the known ones out. Take one when you adopt SpotBugs
on a codebase with many findings:

```bash
./gradlew spotbugsMain --continue
mkdir -p config/spotbugs
cp build/reports/spotbugs/main.xml config/spotbugs/baseline.xml
```

```kotlin
sterling {
    spotbugs { baselineFile = file("config/spotbugs/baseline.xml") }
}
```

Commit the file, then fix findings and shrink it over time. A few things to
know:

- Findings are matched by what they are (the pattern, the class, the method
  and its signature, the field), not by line number, so edits above a known
  finding don't bring it back. Renaming or moving the class, method or field,
  or changing the method's signature, does.
- SpotBugs reports repeats of one pattern in one method as a single finding,
  so a second one added to a baselined method stays hidden.
- Refresh the file only to accept findings on purpose, and from a run
  *without* the baseline set: a run with it writes only the new findings, so
  copying that report would drop the known ones. The XML holds absolute paths
  and timestamps, so every refresh shows as a diff.
- A SpotBugs upgrade that changes what a detector records can bring known
  findings back, so a bump is reviewed like any other change in findings.

## Coverage

Coverage is measured on every `Test` task in the project: `test`, and any
JVM test suite such as `integrationTest`. `stlCov` runs them all, then
`jacocoTestReport` writes HTML and XML reports from their combined execution
data and `stlCov` checks them against the thresholds. To count only some of
them, name them in `coverage.testTasks`; the others run without the JaCoCo
agent. With coverage off, no test task gets the agent at all.

Classes compiled from generated sources are always left out of the report
and the verification: the same classes SpotBugs skips, from source
directories under `build/generated` (OpenAPI generators and the like) and
annotation processors' output (MapStruct and others), each with its nested
classes. `stlGeneratedClasses` lists them in
`build/sterling/generated-classes.txt`. There's no setting for this: JaCoCo
can't filter by source path, and the `@Generated` those generators add
(`javax` or `jakarta`) is kept only in source, where JaCoCo can't see it.

With the `org.springframework.boot` plugin applied, the application's main
class is left out too, with its nested classes: the class Spring Boot's
`resolveMainClassName` finds, or the one `springBoot { mainClass }` names.
Tests rarely run its `main` method, and every Boot service used to need an
exclude for it.

JaCoCo itself ignores classes and methods annotated with any annotation whose
name contains `Generated` and that's kept in the class file, such as one of
your own. It's Java's equivalent of `# pragma: no cover`. For generated code
that lives somewhere else, use `coverage.excludes`.

**Lombok** 1.18.34 and later mark the code they write with
`@lombok.Generated`, so getters, `equals`, builders and the rest don't count
against coverage. Error Prone skips its warnings in that code, and NullAway
relies on the annotation to leave Lombok's code unchecked, so don't turn it
off with `lombok.addLombokGeneratedAnnotation = false`. On an older Lombok,
turn it on in a `lombok.config` at the project root:

```properties
config.stopBubbling = true
lombok.addLombokGeneratedAnnotation = true
```

NullAway's Lombok support is best effort: `@Builder`, `@Data`, `@Value` and
`@Builder.Default` on a `@Nullable` field work in `@NullMarked` code.

`coverage.excludes` patterns match class files under the classes directory,
such as `com/example/Legacy*`. End them with `*`: nested and anonymous
classes compile to their own files, like `Legacy$1.class`, which
`com/example/Legacy.class` alone would miss.

### New-code coverage

A service at 35% coverage can't pass an 80% threshold, and lowering the
threshold to 35% lets new code in untested. Set `coverage.newCodeFrom` to a git
reference and `stlCov` measures only the lines changed since it, against the same
`coverage.instruction` and `coverage.branch` thresholds:

```kotlin
sterling {
    coverage {
        newCodeFrom = "origin/main"
    }
}
```

CI can pass the pull request's base without a script change:
`-Psterling.coverage.newCodeFrom=origin/main`.
The setting defaults to that property, and then to
[`format.ratchetFrom`](configuration.md#settings), so a project that ratchets
formatting from a branch measures new code from the same one. A value in the
build script wins over both.

- **Which lines are new.** The lines on the new side of a diff from the merge base
  of the reference and `HEAD` to the working tree. That counts commits on this
  branch, uncommitted edits and files git doesn't track yet, and leaves out files
  `.gitignore` names (even ones already tracked) and whatever the reference's branch
  gained after the branch point. A renamed file counts only the lines edited in it,
  committed or not. A line that differs only in its line ending or trailing blanks
  isn't changed, so a Windows checkout that writes CRLF isn't all new.
- **Beside `format.ratchetFrom`.** Both start from the merge base of the reference
  and `HEAD` and look at the working tree, but Spotless's ratchet judges whole files
  (a renamed file is all new), counts tracked files `.gitignore` names, and quietly
  uses the reference's own tree when a shallow clone has no merge base. New-code
  coverage counts lines, follows renames, and fails there, as below.
- **What is measured.** The instructions and branches JaCoCo reports on those
  lines, in the same classes as the overall check: generated classes, the Spring
  Boot main class and `coverage.excludes` stay out. Comments, imports, blank
  lines and test sources have no instructions, so a change to them passes.
- **No code, no check.** A change with no changed line that has an instruction or
  a branch passes, and says so: `New code since origin/main (merge base 1a2b3c4):
  no changed lines with code`.
- **The task.** `stlCov` runs `stlCovNewCode` instead of
  `jacocoTestCoverageVerification`, so the overall figure no longer fails the
  build. Run `jacocoTestCoverageVerification` yourself to check both.
- **Failures** name the lines, at most 50, then how many more:

  ```text
  New code since origin/main (merge base 1a2b3c4) is below the thresholds:
    instruction: 40.0% (4 of 10; below minimum 80%)
    branch: 50.0% (1 of 2; below minimum 70%)
  src/main/java/com/example/Foo.java:42 [JaCoCo:INSTRUCTION] new line not covered
  src/main/java/com/example/Foo.java:57 [JaCoCo:BRANCH] new line: 1 of 2 branches missed
  ```

  Only a counter below its threshold lists lines. They're also reported through
  Gradle's Problems API with their file and line.
- **A reference git can't read fails the build,** never passes it: one that
  isn't found (fetch it, or fix the setting), a shallow clone without history
  back to the merge base (check out with `fetch-depth: 0` in GitHub Actions,
  or fetch the base branch), and a project that isn't in a git work tree. A
  project in a subdirectory of the repository works; paths print relative to
  the root project.
- **No report, no pass.** When no test ran with coverage and a changed file is one
  of main's sources, `stlCovNewCode` fails saying so, rather than passing for want of
  data. With both thresholds at 0 there's nothing to enforce, so it passes and says
  there was no report.

## Where the reports are

| Tool | Output |
|---|---|
| google-java-format | `stlFmtCheck` lists the unformatted files; `stlFmt` fixes them |
| Error Prone and NullAway | The compiler output of every source set's compile task, with no report file |
| SpotBugs | `build/reports/spotbugs/main.html`, `main.xml` and `main.sarif` |
| JaCoCo | `build/reports/jacoco/test/html/index.html` and `jacocoTestReport.xml` |

## Reading Sterling's output

Error Prone and NullAway findings are javac's own diagnostics, which IDEs,
CI and coding agents already parse:

```text
/work/repo/src/main/java/app/App.java:11: error: [NullAway] dereferenced expression 'find()' is @Nullable
```

SpotBugs and JaCoCo findings print one per line in Sterling's console format,
version 1:

```text
<path>[:<line>] [<Tool>:<Rule>] <message>
```

The path is the source file's, relative to the root project and with `/`
separators, so it opens from the repository root. The line is left out when a
finding has none, as with coverage. `stlInfo --json` reports the version as
`consoleFormat`. Changing the shape of a printed line raises it, and the
[upgrade notes](upgrading.md) say so.

To turn these lines and javac's into pull request annotations in GitHub
Actions, copy [`sterling-problem-matcher.json`](sterling-problem-matcher.json)
to `.github/` in your repository, and register it in a step before the build:
`echo "::add-matcher::.github/sterling-problem-matcher.json"`.

SpotBugs findings and coverage shortfalls are also reported through Gradle's
Problems API, as problems in a `Sterling` group, so they appear in
`build/reports/problems/problems-report.html` with the javac diagnostics Gradle
already lists there. Each SpotBugs finding has its file and line and its rank
and priority, and the report lists all of them, not only the 50 the console
prints. A coverage shortfall ends with its project's name, such as
`in project ':api'`, so a multi-module report tells the modules apart. The API
is incubating: if a Gradle release changes it, Sterling logs that at info level
and the console lines, which this doesn't replace, are unaffected. From Gradle
9.7 on, every problem a plugin reports shows as a warning in that report,
whatever its severity.

When `stlSec` or `stlCov` fails, the console says why, so neither report has
to be opened first:

- **SpotBugs** (`stlSecSummary`, after `spotbugsMain`): one line per finding,
  `src/main/java/com/example/Foo.java:42 [SpotBugs:NP_NULL_ON_SOME_PATH] message`,
  at most 50, then `... and N more:` with the HTML report's path.
- **JaCoCo** (`stlCovSummary`, after a failed verification): the measured
  instruction and branch coverage against the thresholds, then, for each one
  below its threshold, the ten source files with the most missed instructions
  or branches, such as
  `src/main/java/com/example/Foo.java [JaCoCo:INSTRUCTION] 12 of 40 missed` or
  `src/main/java/com/example/Foo.java [JaCoCo:BRANCH] 3 of 8 missed`
  (a class whose source isn't found keeps its package path). It prints
  nothing when the verification passes.
- **New-code coverage** (`stlCovNewCode`, with `coverage.newCodeFrom` set): the
  measurements, then up to 50 uncovered lines, each
  `src/main/java/com/example/Foo.java:42 [JaCoCo:INSTRUCTION] new line not covered`
  or `[JaCoCo:BRANCH] new line: 1 of 2 branches missed`, then `... and N more`.
  The path and line match javac's format, so the problem matcher annotates them.

Neither changes the outcome: `spotbugsMain` and the verification fail as
they always did.

## Suppressing one finding

Fix the code when you can. When a finding is wrong, or right but not worth
the change, suppress that one finding rather than turning a check off:

| Tool | How |
|---|---|
| Error Prone | `@SuppressWarnings("CheckName")` on the method, field or class, with the check name from the finding |
| NullAway | `@SuppressWarnings("NullAway")`, or `@Nullable` where null really is allowed |
| SpotBugs | `@SuppressFBWarnings(value = "PATTERN", justification = "...")`, from `compileOnly("com.github.spotbugs:spotbugs-annotations:4.10.5")`; or a `<Match>` in `spotbugs.excludeFilter` |
| Coverage | An annotation of your own whose name contains `Generated`, kept in the class file (`@Retention(CLASS)`); or `coverage.excludes` for whole classes |

To turn a check off everywhere, see
[Settings](configuration.md#settings): `errorProne { disable("CheckName") }`,
or `spotbugs.excludeFilter` for a SpotBugs pattern.
