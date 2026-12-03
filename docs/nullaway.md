# NullAway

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

## Locking main with requireExplicitNullMarking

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
| `NullAway:JSpecifyMode` | `true` when `nullAway.jspecifyMode` is on | See [above](#nullaway) |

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
| Nullness of a generic method's type variable | `@SuppressWarnings("NullAway")`, see [NullAway#1075](https://github.com/apache/nullaway/issues/1075) |

Arrays need the annotation in the right place: `@Nullable Object[]` allows
null elements, `Object @Nullable []` a null array, and both together allow
both. NullAway checks array elements only in JSpecify mode. For a nested or
qualified type, the annotation goes after the last dot:
`Cache.@Nullable ValueWrapper`.
