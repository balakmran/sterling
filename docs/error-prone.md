# Error Prone

- **Task:** `stlLint`, which compiles every source set with Error Prone
- **Version:** Error Prone 2.54.0, [or another you
  choose](tools.md#using-a-different-tool-version)
- **Profiles:** on in all three. Errors fail compilation in `STANDARD`, and
  warnings do too in `STRICT`. Neither fails it in `LENIENT`
- **Fixes:** [`stlFix`](#fixing-with-stlfix) fixes six checks, plus any you add
  to [`patchChecks`](configuration.md#errorpronepatchchecks)
- **Report:** the compile task's output and the [findings
  file](tools.md#the-findings-file)
- **Turn off:** `sterling { errorProne { enabled = false } }`, which also turns
  off NullAway

Error Prone runs inside every Java compilation, and `stlLint` compiles every
source set except Spring Boot's AOT ones.

Error-level findings fail compilation unless `errorsAsWarnings` is on, as in
`LENIENT`, where they print as warnings. Warnings fail it only when
`warningsAsErrors` is on, as in `STRICT`. You can't turn on both settings while
Error Prone is on.

Sterling also raises javac's limits of 100 printed errors and 100 printed
warnings to 10,000 in every profile. Error Prone skips sources under
`build/generate*` and doesn't report warnings in code annotated with
`@Generated`.

## Check severities

Use `errorProne { }` to set the severity of a check. The name is the one Error
Prone prints with each finding:

```kotlin title="build.gradle.kts"
sterling {
    errorProne {
        disable("UnusedVariable")                // off
        warn("SystemOut")                        // a warning, even for a check that's off by default
        error("JavaUtilDate", "DefaultCharset")  // fails compilation
    }
}
```

A check set to `error` is still only a warning when `errorsAsWarnings` is on, as
in `LENIENT`. A check set to `warn` fails compilation only when
`warningsAsErrors` is on, as in `STRICT`. In `STANDARD`, use `error` to enforce
a rule. [What fails the build](configuration.md#what-fails-the-build) shows
every kind of finding in each profile.

The last setting for a check wins, so a module can enforce a check its
convention plugin turned off. If you set a severity on `options.errorprone` in a
`JavaCompile` configuration, it overrides Sterling's but doesn't follow
`errorsAsWarnings`. `NullAway` and `RequireExplicitNullMarking` severities are
ignored when NullAway is off. `stlInfo` counts the checks at each severity, and
`stlInfo --json` lists them in `disabledChecks`, `warnChecks`, and
`errorChecks`.

## Gating new code only

In code that already has findings, set `errorProne.newCodeFrom` to a git
reference. `stlLint` then fails only on findings on the code you changed:

```kotlin title="build.gradle.kts"
sterling {
    errorProne {
        newCodeFrom = "origin/main"
    }
}
```

It covers Error Prone, NullAway, and javac's own warnings. What fails on new
code is what would fail without the setting: errors, and warnings too when
`warningsAsErrors` is on, as in `STRICT`. Findings elsewhere are reported as
warnings. A finding is on new code when any of these is true:

- its line changed since the merge base of the reference and `HEAD`, including
  uncommitted changes and new files
- it's on the line just before or after one you deleted
- its message names a changed line
- it's NullAway's, about a field, method, assignment, or `return` that you
  changed on any line, such as an annotation above a field that nothing
  initializes, or the last branch of a returned `switch`

A submodule's files are compared with the commit it was at in the merge base. If
its clone doesn't have that commit, all of its code counts as new.

> [!WARNING]
> A change can cause a finding on a line it didn't touch. If you make a method
> `@Nullable`, for example, NullAway reports its old callers that don't check
> for null, and those findings don't fail the build. Neither does one that's a
> few lines below a null check you deleted, or one on the first line of a call
> when you changed only a later line of it.

The compile tasks then report every error as a warning, so a module with old
findings doesn't stop the modules that depend on it. The exception is
`UnicodeDirectionalityCharacters`, which Error Prone doesn't let a build turn
down: a bidirectional control character fails the compile on old lines too, and
in `LENIENT`. Write it as an escape, such as `\u202E`, instead. `stlLintNewCode`, which
`stlLint` runs after them, prints the new findings and fails:

```text
core/src/main/java/app/Orders.java:42 [NullAway:NullAway] dereferenced expression 'order' is @Nullable
New code since origin/main (merge base 1a2b3c4): 1 finding. 310 elsewhere, in core/build/sterling/findings.json
```

`compileJava` on its own fails only on code javac can't compile. A `JavaCompile`
task that `stlLint` doesn't run, such as one you registered yourself, still
fails on every finding.

Severities you set on `options.errorprone` count too. A check you make a warning
there doesn't fail on new code, and one you make an error there fails only on new
code. Flags from `errorproneArgumentProviders` don't count. Warnings in [generated
code](#generated-code) don't fail `STRICT` while this is set.

The reference needs the same git history as [new-code
coverage](coverage.md#new-code-coverage) does. To set it for every tool at once,
see [Gate only new code](adopting.md#gate-only-new-code).

## Generated code

Sterling treats sources as generated if they are in a directory under `build`
whose name starts with `generate`, such as:

- `build/generated`
- `build/generate-resources` (OpenAPI Generator's default)
- `build/generated-src` (jOOQ and ANTLR)
- `build/generated-main-avro-java` (Avro)

If the project moves its build directory, for example with
`layout.buildDirectory = rootDir.resolve("out/core")`, the same directories
under the new location, such as `out/core/generated`, count too.

Error Prone, NullAway, formatting, SpotBugs, and coverage all skip these
sources. Code generated anywhere else is checked like code you wrote, so point
the generator at a directory under `build/generated`.

## Lombok

Sterling turns off `StringConcatToTextBlock`, which suggests text blocks. The
check [crashes on the null
checks](https://github.com/google/error-prone/issues/4918) that Lombok generates
for `@NonNull`, and the crash fails compilation in every profile. To turn it
back on in a project without Lombok:

```kotlin title="build.gradle.kts"
sterling {
    errorProne { warn("StringConcatToTextBlock") }
}
```

The check was added in Error Prone 2.37.0. If your project overrides Error Prone
with an older version, it also needs
`options.errorprone.ignoreUnknownCheckNames = true`.

## Gradle plugins

When the `java-gradle-plugin` plugin is applied, Sterling turns off
`JavaxInjectOnAbstractMethod` and `InjectOnConstructorOfAbstractClass`. Gradle
injects services into abstract `@Inject` getters and through the `@Inject`
constructors of abstract classes, as its documentation shows, and both checks
reject that. The first is an error, and the second is a warning that fails under
`warningsAsErrors`. The order in which you apply the two plugins doesn't matter,
and you can still set a severity:

```kotlin title="build.gradle.kts"
sterling {
    errorProne { error("JavaxInjectOnAbstractMethod") }
}
```

A `buildSrc` or `build-logic` build that applies only `java` keeps both checks
on. Apply `java-gradle-plugin` there, as Gradle recommends for plugins.

## Keeping Error Prone loaded between compiles

Gradle keeps its compiler process running between compiles, but it reloads the
annotation processor path each time. Normally that means Error Prone and
NullAway start cold for every module and source set, even in a warm process.

Sterling keeps them loaded instead. `stlErrorProneLoader` writes a small jar to
`build/sterling`, and the `errorprone` configuration puts it ahead of Error
Prone's jar. The small jar contains a javac plugin that starts the same Error
Prone, with the same options, from classes the process has already loaded. On a
five-module sample, this cuts a clean build with a warm daemon from 4.2 to 2.9
seconds. A build that starts a new compiler process only gains from the second
compile on.

Findings don't change, and you don't have to configure anything. Error Prone is
still reloaded for each compile, as it is without Sterling, when:

- a jar on the annotation processor path wasn't downloaded by Gradle, such as
  checks built by another module, or a file from `mavenLocal()` or a `libs`
  directory. The contents of such a jar can change under the same name.
- the compile runs inside the Gradle daemon instead of in a separate compiler
  process.

## Spring Boot AOT

When the `org.springframework.boot.aot` plugin is applied, `stlLint`, `stlFix`,
`stlFmt`, and `stlFmtCheck` cover every source set except `aot` and `aotTest`.
None of them runs `processAot` or `processTestAot`. Those tasks refresh the
application context, which can fail if it needs configuration that only the
running app has. The order in which you apply the two plugins doesn't matter,
because Sterling picks the source sets by name once the task graph is built.

`compileAotJava`, `compileAotTestJava`, and `nativeCompile` still compile the
AOT sources when a build asks for them, and they pass under `STRICT`. Error
Prone skips the generated AOT code anyway, because it's under `build/generated`.

Because formatting skips these source sets, a hand-written `src/aot/java` isn't
formatted (see [Formatting](formatting.md)).

## Fixing with stlFix

`stlFix` applies Error Prone's suggested fixes to your sources, then runs
`stlFmt`:

```bash
./gradlew stlFix
```

It compiles every source set, except Spring Boot's AOT ones, with Error Prone in
patch mode, and rewrites the files in place. It always runs, so it's never up to
date or taken from the build cache. It fixes the checks in
`errorProne.patchChecks`:

| Check | What it fixes |
|---|---|
| `AnnotationPosition` | Puts a type-use annotation such as JSpecify's `@Nullable` after the modifiers, directly before the type: `private @Nullable String note;` (Google Java Style §4.8.5.1) |
| `MissingOverride` | Adds `@Override` |
| `UnnecessaryParentheses` | Removes parentheses around simple expressions, as in `(x)` |
| `OperatorPrecedence` | Adds parentheses where `&&`/`||` or shifts are mixed |
| `PatternMatchingInstanceof` | Replaces an `instanceof` and its cast with a pattern |
| `EmptyBlockTag` | Removes empty Javadoc block tags |

`stlFix` turns these checks on as warnings for that run only, so
`AnnotationPosition` isn't enforced afterwards. To enforce it, add
`errorProne { error("AnnotationPosition") }`.

If you turn a check off with `errorProne.disable(...)`, `stlFix` skips it too.
With Error Prone off, `stlFix` only formats. It doesn't fail on findings it
can't fix, so run `stlLint` afterwards to see what's left. It never changes
[generated code](#generated-code).

> [!WARNING]
> Some Error Prone fixes change behavior. Removing an unused variable can drop a
> side effect, and removing an unused method breaks code that calls it by
> reflection, so those checks aren't in the default list. Read what a check
> rewrites before you add it, and review the diff.

To add a check to the defaults:

```kotlin title="build.gradle.kts"
sterling {
    errorProne {
        patchChecks.add("UnusedMethod")
    }
}
```

> [!NOTE]
> `stlFix` changes sources, so it can't run in the same build as `stlCheck`,
> `stlLint`, `stlBugs`, `stlCov`, `stlFmtCheck`, or `check`. Run it, review and
> commit the result, and then run the gate.
