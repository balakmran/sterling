# NullAway

- **Task:** `stlLint`, as part of Error Prone
- **Version:** NullAway 0.14.4 and JSpecify 1.0.1, [or others you
  choose](tools.md#using-a-different-tool-version)
- **Profiles:** on in all three, for `@NullMarked` code only. Findings fail
  compilation except in `LENIENT`, and `STRICT` adds [JSpecify
  mode](#jspecify-mode-and-library-apis)
- **Fixes:** no automatic fixes. Annotate what may be null, or check it before
  use
- **Report:** the compile task's output, the [findings
  file](tools.md#the-findings-file), and the count of `@NullMarked` packages in
  `stlInfo`
- **Turn off:** `sterling { nullAway { enabled = false } }`

NullAway only checks packages marked `@NullMarked`, so you can adopt it one
package at a time:

```java
// src/main/java/com/example/orders/package-info.java
@NullMarked
package com.example.orders;

import org.jspecify.annotations.NullMarked;
```

Inside that package, annotate anything that may be null with `@Nullable`.
NullAway fails compilation wherever such a value is used without a null check.

## Tracking progress

`stlInfo` shows your progress, as in `3 of 7 main packages @NullMarked`. It
counts the directories with Java files under main's source directories (outside
`build/generate*`), and how many of them have `@NullMarked` in their
`package-info.java`. A `@NullMarked` module (in `module-info.java`) marks them
all. Classes that you mark individually aren't counted.

Packages with `@NullUnmarked` in their `package-info.java` are counted
separately, as in `5 of 7 main packages @NullMarked, 2 @NullUnmarked`. As in
NullAway, `@NullUnmarked` on a package overrides a `@NullMarked` module.

To see which packages are left, read `nullAway.packages.unmarked` in
`stlInfo --json`. It lists the packages with neither annotation, sorted by name,
and it's empty once the module is `@NullMarked`. A class in the default package,
which can't have a `package-info.java`, shows up as `""`.

## Gating new code only

NullAway follows [`errorProne.newCodeFrom`](error-prone.md#gating-new-code-only),
because it runs inside Error Prone. With it set, only findings on changed code
fail `stlLint`.

Marking a package changes one line, but it makes NullAway check every line of
the package. The findings it adds are on lines you didn't change, so they're
reported as warnings and the gate passes. Look for `NullAway` findings in the
[findings file](tools.md#the-findings-file) after you mark a package, and fix
them in the same pull request.

## JSpecify mode and library APIs

`nullAway.jspecifyMode` also checks nullness in generic type arguments
(`List<@Nullable String>`), arrays, and varargs. It's on only in `STRICT`.
Spring says the mode is still under development and recommends turning it on as
a second step, once a codebase is clean without it, because it causes most of
the false positives in generic and lambda-heavy code.

When NullAway is on, Sterling adds [JSpecify](https://jspecify.dev) to the
compile-only configuration of every source set (`compileOnly`,
`testCompileOnly`, `integrationTestCompileOnly`, `testFixturesCompileOnly`, and
so on), so you don't have to add the dependency. Spring Boot 4 apps also get it
through `spring-core`.

> [!TIP]
> If you publish a **library** that uses JSpecify annotations in its public API,
> declare `api("org.jspecify:jspecify:1.0.1")` so that Kotlin callers and other
> downstream tools can see them.

## Locking main with requireExplicitNullMarking

NullAway skips unmarked packages, so it silently ignores a new package that
nobody marks. When you set `nullAway.requireExplicitNullMarking = true`,
Sterling turns on NullAway's `RequireExplicitNullMarking` check for `main`. An
unmarked class then fails compilation with `[RequireExplicitNullMarking]`:

```kotlin title="build.gradle.kts"
sterling {
    nullAway { requireExplicitNullMarking = true }
}
```

A top-level class passes if the class, its package (in `package-info.java`), or
its module (in `module-info.java`) has `@NullMarked` or `@NullUnmarked`. The
nearest annotation decides, so a `@NullUnmarked` package inside a `@NullMarked`
module passes, and NullAway skips it. The default package can't have a
`package-info.java`, so each class in it needs the annotation.

The check runs only on `compileJava`, so `test`, `integrationTest`, and test
fixtures don't need a `package-info.java`. It doesn't flag nested classes, such
as Lombok's builders, or sources under `build/generate*`.

A finding is an error, or a warning when `errorsAsWarnings` is on, as in
`LENIENT`. The setting does nothing if `nullAway.enabled` or
`errorProne.enabled` is false, and
`errorProne { disable("RequireExplicitNullMarking") }` turns the check off.

The setting is off in every profile, because it fails every class in a package
that isn't marked yet. Turn it on when `stlInfo` shows
`N of N main packages @NullMarked`. If you keep some packages `@NullUnmarked` on
purpose, turn it on when `unmarked` in `stlInfo --json` is empty. `stlInfo` then
adds `explicit null marking required` to its NullAway line, and every new
package needs a `package-info.java` with `@NullMarked`.

## NullAway with Spring

When NullAway is on, Sterling passes it these options on every Java compilation:

| Option | Value | What it does |
|---|---|---|
| `NullAway:OnlyNullMarked` | `true` | Checks only `@NullMarked` code |
| `NullAway:CheckContracts` | `true` | Checks that a method's body keeps its `@Contract` when the contract ends in `!null`, such as `!null -> !null`. NullAway doesn't verify `-> fail` |
| `NullAway:HandleTestAssertionLibraries` | `true` | Treats AssertJ and JUnit assertions, such as `assertThat(x).isNotNull()`, as null checks |
| `NullAway:JSpecifyMode` | `true` when `nullAway.jspecifyMode` is on | See [above](#jspecify-mode-and-library-apis) |

You don't need Spring's
`CustomContractAnnotations=org.springframework.lang.Contract`, because NullAway
honors any annotation named `Contract`. After `Assert.notNull(x, "...")`, it
knows that `x` isn't null, and AssertJ's contracts work the same way.
`CheckContracts` can report findings in code that compiled before, but only in
`@NullMarked` code.

To change one of these options, set it on the compilation. Your value overrides
Sterling's:

```kotlin title="build.gradle.kts"
import net.ltgt.gradle.errorprone.errorprone

tasks.withType<JavaCompile>().configureEach {
    options.errorprone.option("NullAway:CheckContracts", "false")
}
```

NullAway ignores an explicit `@Nullable` on code that isn't `@NullMarked`, such
as a library or a package you haven't marked yet. To respect it, set
`NullAway:AcknowledgeRestrictiveAnnotations` to `"true"` the same way. It's off
in `LENIENT` and `STANDARD` because libraries often declare `@Nullable` on
results that can't be null where you call them. With `nullAway.jspecifyMode` on,
as in `STRICT`, it's always on.

> [!NOTE]
> JSpecify mode needs javac to keep type annotations on compiled classes. That
> works on JDK 22 or later, or on JDK 21.0.8+ with
> `-XDaddTypeAnnotationsToSymbol=true`, which the Error Prone Gradle plugin
> adds. Some vendors' JDK 21 builds don't support the flag. If yours doesn't,
> use a JDK 22+ toolchain for `STRICT`.

NullAway can't follow every Spring pattern. Spring's [null-safety
guide](https://docs.spring.io/spring-framework/reference/core/null-safety.html)
lists the known limits and how to suppress each one:

| Case | Suppression |
|---|---|
| A field set after construction, as in `InitializingBean.afterPropertiesSet()` | `@SuppressWarnings("NullAway.Init")` on the field, constructor, or class |
| A path that can't happen, which NullAway's dataflow can't see | `@SuppressWarnings("NullAway") // Dataflow analysis limitation` |
| A null check outside a lambda, used inside it | `@SuppressWarnings("NullAway") // Lambda` |
| Reflection known to return non-null | `@SuppressWarnings("NullAway") // Reflection` |
| `Map.get` with a key known to be present | `@SuppressWarnings("NullAway") // Well-known map keys` |
| Overriding a method whose superclass doesn't declare nullness | `@SuppressWarnings("NullAway") // Overridden method does not define nullability`. Nullness annotations aren't inherited, so repeat them on overrides |
| Nullness of a generic method's type variable | `@SuppressWarnings("NullAway")`, see [NullAway#1075](https://github.com/apache/nullaway/issues/1075) |

This table shows where `@Nullable` goes on arrays and nested types. Array
elements are only checked in JSpecify mode:

| Syntax | Meaning |
|---|---|
| `@Nullable Object[]` | Array with nullable elements |
| `Object @Nullable []` | Nullable reference to an array |
| `@Nullable Object @Nullable []` | Nullable array of nullable elements |
| `Cache.@Nullable ValueWrapper` | Annotation goes after the last dot on a qualified type |

## Test code

NullAway checks every source set, including tests. If main marks a package
`@NullMarked`, test classes in that package are `@NullMarked` too, because the
annotation comes from main's `package-info.java`. Most of what NullAway reports
in tests is one of these:

| Case | Fix |
|---|---|
| A test passes `null` on purpose, to check what the code does with it | `@SuppressWarnings("NullAway") // Test passes null on purpose` on the test method |
| A field set reflectively, such as by `JacksonTester.initFields(this, ...)` | `@SuppressWarnings("NullAway.Init")` on the field or class |
| A field injected through an annotation NullAway doesn't know, such as Spring's `@Value` | List the annotation in `NullAway:ExcludedFieldAnnotations` on `compileTestJava` (below) |
| A lookup the test knows succeeds, such as `body.get("id")` | `Objects.requireNonNull(body.get("id"))`, which also fails the test clearly if it doesn't |
| A whole test class not worth annotating yet | `@NullUnmarked` on the class |

AssertJ and JUnit assertions already count as null checks
(`HandleTestAssertionLibraries`). NullAway also skips fields that a
`@BeforeEach` method sets, and fields that Mockito, Spring, and JUnit inject,
such as those with `@Mock`, `@Autowired`, `@MockitoBean`, and `@TempDir`. To
skip fields with another annotation in tests only, add it to NullAway's list:

```kotlin title="build.gradle.kts"
import net.ltgt.gradle.errorprone.errorprone

tasks.named<JavaCompile>("compileTestJava") {
    options.errorprone.option(
        "NullAway:ExcludedFieldAnnotations",
        "org.springframework.beans.factory.annotation.Value",
    )
}
```

## Lombok

NullAway skips classes marked `@lombok.Generated`, so it doesn't check the code
Lombok generates. A builder class that you write yourself isn't marked, for
example a `public static class Builder {}` declared for its Javadoc. NullAway
checks the fields Lombok adds to it and reports "initializer method does not
guarantee @NonNull fields" on the `@Builder` annotation. Put `@NullUnmarked` on
that class. [Coverage](coverage.md#lombok) covers the rest of the Lombok setup.
