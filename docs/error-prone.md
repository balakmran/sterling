# Error Prone

- **Task:** `stlLint`, which compiles every source set with it
- **Version:** Error Prone 2.53.0, [or another you
  choose](tools.md#using-a-different-tool-version)
- **Profiles:** on in all three. Errors fail compilation in `STANDARD`, warnings
  too in `STRICT`, and nothing in `LENIENT`
- **Fixes:** [`stlFix`](#fixing-with-stlfix) applies the fixes of six checks,
  and of any you add to [`patchChecks`](configuration.md#errorpronepatchchecks)
- **Report:** the compile task's output, and the [findings
  file](tools.md#the-findings-file)
- **Turn off:** `sterling { errorProne { enabled = false } }`, which turns
  NullAway off too

Error Prone runs inside every Java compilation (`stlLint` compiles every source
set except Spring Boot's AOT ones):

- **Error-level findings** fail compilation unless `errorsAsWarnings` is on (as
  in `LENIENT`, where they print as warnings).
- **Warnings** fail compilation only with `warningsAsErrors` (as in `STRICT`).
  Setting both `errorsAsWarnings` and `warningsAsErrors` together is rejected
  while Error Prone is on.
- **Diagnostic caps:** on every profile, javac's limits of 100 printed warnings
  and 100 errors are raised to 10,000.
- **Generated code:** sources under `build/generate*` are skipped, and warnings
  in code annotated `@Generated` are ignored.

## Check severities

`errorProne { }` sets a check's severity, by the name Error Prone prints with each
finding:

```kotlin title="build.gradle.kts"
sterling {
    errorProne {
        disable("UnusedVariable")                // off
        warn("SystemOut")                        // a warning, even for a check that's off by default
        error("JavaUtilDate", "DefaultCharset")  // fails compilation
    }
}
```

An `error` check is a warning while `errorsAsWarnings` is on, as in `LENIENT`, and a
`warn` check fails compilation only with `warningsAsErrors`, as in `STRICT`. On
`STANDARD`, only `error` enforces a rule. [What fails the build](configuration.md#what-fails-the-build)
shows every kind of finding on each profile.

The last setting for a check wins, so a module can enforce a check its convention
plugin turned off. A severity set on `options.errorprone` in your own `JavaCompile`
configuration wins over Sterling's, but doesn't follow `errorsAsWarnings`. `NullAway`
and `RequireExplicitNullMarking` are ignored while NullAway is off. `stlInfo` counts
the checks at each severity, and `stlInfo --json` lists them in `disabledChecks`,
`warnChecks` and `errorChecks`.

## Generated code

Sources in a directory under `build` whose name starts with `generate` count as
generated:

- `build/generated`
- `build/generate-resources` (OpenAPI Generator's default)
- `build/generated-src` (jOOQ and ANTLR)
- `build/generated-main-avro-java` (Avro)

Error Prone and NullAway skip them, and so do formatting, SpotBugs and coverage.
Code a generator writes anywhere else is checked like your own; point the
generator at a directory under `build/generated`.

## Lombok

Sterling turns `StringConcatToTextBlock` off. It suggests text blocks, and
[crashes on the null checks](https://github.com/google/error-prone/issues/4918)
Lombok generates for `@NonNull`, which fails the compilation in every profile.
To turn it back on in a project without Lombok:

```kotlin title="build.gradle.kts"
sterling {
    errorProne { warn("StringConcatToTextBlock") }
}
```

The check arrived in Error Prone 2.37.0. A project that overrides Error Prone
with an older version also needs `options.errorprone.ignoreUnknownCheckNames = true`.

## Gradle plugins

With the `java-gradle-plugin` plugin applied, Sterling turns off
`JavaxInjectOnAbstractMethod` and `InjectOnConstructorOfAbstractClass`. Gradle
injects services into abstract `@Inject` getters and through `@Inject`
constructors of abstract classes, as its documentation shows, and both checks
reject that: the first is an error, the second a warning that fails under
`warningsAsErrors`. The order the two plugins are applied in doesn't matter,
and a severity you set still wins:

```kotlin title="build.gradle.kts"
sterling {
    errorProne { error("JavaxInjectOnAbstractMethod") }
}
```

A `buildSrc` or `build-logic` build that applies only `java` keeps both checks;
apply `java-gradle-plugin` there, as Gradle recommends for plugins.

## Kept loaded between compiles

Gradle keeps its compiler process running between compiles, but loads the annotation
processor path afresh for each one. Error Prone and NullAway would start cold in every
module and every source set, however warm the process is.

Sterling keeps them loaded. `stlErrorProneLoader` writes a small jar to `build/sterling`,
and the `errorprone` configuration puts it ahead of Error Prone's own. It holds a javac
plugin that starts the same Error Prone, with the same options, from classes the process
keeps. On a five-module sample, a clean build with a warm daemon drops from 4.2 to 2.9
seconds. A build that starts a new compiler process gains only from the second compile on.

Findings don't change, and there's nothing to set. Error Prone is loaded afresh, as it is
without Sterling, when:

- a jar on the annotation processor path isn't one Gradle downloaded, such as checks built
  by another module, or a file from `mavenLocal()` or a `libs` directory: its contents can
  change under the same name.
- the compile runs inside the Gradle daemon, not in a compiler process of its own.

## Spring Boot AOT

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

Formatting leaves these source sets out too, so a hand-written `src/aot/java`
isn't formatted, and `stlFmt` never runs `processAot` (see
[Formatting](formatting.md)).

## Fixing with stlFix

`stlFix` applies Error Prone's own fixes to your sources, then runs `stlFmt`:

```bash
./gradlew stlFix
```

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
`errorProne { error("AnnotationPosition") }`.
`errorProne.disable(...)` takes a check out of the run as well, and with Error
Prone off, `stlFix` only formats. It doesn't fail on findings it can't patch:
run `stlLint` afterwards to see what's left. [Generated code](#generated-code)
is never touched.

> [!WARNING]
> Not every Error Prone fix keeps behaviour. Removing an unused variable can
> drop a side effect, and removing an unused method breaks code that calls it
> by reflection, so those checks aren't in the default list. Read what a check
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
> `stlLint`, `stlBugs`, `stlCov`, `stlFmtCheck` or `check`: run it, review and
> commit the result, then verify.
