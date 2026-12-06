# Error Prone

Error Prone runs inside every Java compilation. Error-level findings fail it
unless `errorsAsWarnings` is on, as it is in `LENIENT`, where they print as
warnings and javac's cap of 100 printed warnings is raised to 10,000.
Warnings fail it only with `warningsAsErrors`; the two settings together are
rejected while Error Prone is on. [Generated code](#generated-code) under
`build/generate*` is skipped entirely, and warnings in code annotated
`@Generated` are ignored. `stlLint` compiles every source set, except Spring
Boot's AOT ones (see [Spring Boot AOT](#spring-boot-aot)).

## Check severities

`errorProne { }` sets a check's severity, by the name Error Prone prints with each
finding:

```kotlin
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
`STANDARD`, only `error` enforces a rule.

The last setting for a check wins, so a module can enforce a check its convention
plugin turned off. A severity set on `options.errorprone` in your own `JavaCompile`
configuration wins over Sterling's, but doesn't follow `errorsAsWarnings`. `NullAway`
and `RequireExplicitNullMarking` are ignored while NullAway is off. `stlInfo` counts
the checks at each severity, and `stlInfo --json` lists them in `disabledChecks`,
`warnChecks` and `errorChecks`.

## Generated code

Sources in a directory under `build` whose name starts with `generate` count as
generated: `build/generated`, `build/generate-resources` (OpenAPI Generator's
default), `build/generated-src` (jOOQ and ANTLR) and
`build/generated-main-avro-java` (Avro). Error Prone and NullAway skip them, and so
do formatting, SpotBugs and coverage.

Code a generator writes anywhere else is checked like your own. Point the generator
at a directory under `build/generated`.

## Lombok

Sterling turns `StringConcatToTextBlock` off. It suggests text blocks, and
[crashes on the null checks](https://github.com/google/error-prone/issues/4918)
Lombok generates for `@NonNull`, which fails the compilation in every profile.
To turn it back on in a project without Lombok:

```kotlin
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

```kotlin
sterling {
    errorProne { error("JavaxInjectOnAbstractMethod") }
}
```

A `buildSrc` or `build-logic` build that applies only `java` keeps both checks;
apply `java-gradle-plugin` there, as Gradle recommends for plugins.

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

Spotless's default target reaches `processAot` through the generated source
directory, so on these projects Sterling sets the Java target to the other
source sets' sources, and a hand-written `src/aot/java` isn't formatted. A
`target(...)` in your build script's `spotless { java { } }` still wins, since
Spotless runs those actions in order and Sterling's comes first; leave the AOT
source directories out of it, or `stlFmt` runs `processAot` again. Only a target
set before Sterling is applied, as in a convention plugin, is replaced.

## Fixing with stlFix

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
`errorProne { error("AnnotationPosition") }`.
`errorProne.disable(...)` takes a check out of the run as well, and with Error
Prone off, `stlFix` only formats. It doesn't fail on findings it can't patch:
run `stlLint` afterwards to see what's left. [Generated code](#generated-code)
is never touched.

Not every fix keeps behaviour. Removing an unused variable can drop a side
effect, so those checks aren't in the default list. Read what a check rewrites
before adding it with `patchChecks.add("...")`, and review the diff.

`stlFix` changes sources, so it can't run in the same build as `stlCheck`,
`stlLint`, `stlSec`, `stlCov`, `stlFmtCheck` or `check`: run it, review and
commit the result, then verify.
