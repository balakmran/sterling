# Formatting

- **Task:** `stlFmtCheck` in the gate, and `stlFmt` to format
- **Version:** google-java-format 2.0.0, which [can't be
  changed](tools.md#using-a-different-tool-version), through Spotless 8.12.0
- **Profiles:** on in all three, in the `GOOGLE` style
- **Fixes:** `stlFmt` fixes every finding
- **Report:** `stlFmtCheck` lists the files that aren't formatted
- **Turn off:** `sterling { format { enabled = false } }`

Sterling formats Java sources with google-java-format through Spotless, following
the Google Java Style Guide:

```bash
./gradlew stlFmt       # format Java sources in place
./gradlew stlFmtCheck  # fail if any source isn't formatted
```

## Choosing a style

| Option | Effect | When to use |
|---|---|---|
| `FormatSettings.Style.GOOGLE` (default) | 2-space indentation | New projects, or codebases taking the [one-time reformat](adopting.md#reformatting-and-first-findings) |
| `FormatSettings.Style.AOSP` | 4-space indentation | Existing codebases already indented by 4 spaces |
| `ratchetFrom` | Formats only files changed since a git reference | Adopting incrementally without touching unrelated files |

`AOSP` and `ratchetFrom` combine:

```kotlin title="build.gradle.kts"
import dev.balakmran.sterling.FormatSettings

sterling {
    format {
        style = FormatSettings.Style.AOSP
        ratchetFrom = "origin/main"
    }
}
```

> [!NOTE]
> `AOSP` saves nothing on code indented with tabs: google-java-format indents
> with spaces in both styles, so every indented line changes. Format only what
> changes there, with `format.ratchetFrom`.

## Annotations

By default, Sterling formats annotations as google-java-format does (Google
Java Style §4.8.5): declaration annotations sit one per line before the
declaration, and a lone field annotation stays on the field's line.

Spotless's `formatAnnotations()` step is off by default: it picks type-use
annotations by name rather than by `@Target`, and joined stacked Bean Validation
annotations onto lines past the 100-column limit. Turn it back on if your build
expects Spotless's grouping:

```kotlin title="build.gradle.kts"
sterling {
    format {
        formatAnnotations = true
    }
}
```

> [!NOTE]
> Files formatted without `formatAnnotations = true` fail `stlFmtCheck` once you
> turn it on, until `stlFmt` runs.

## Using another formatter

To format Java with something else, turn Sterling's formatting off and add your
formatter to Spotless. Sterling then leaves `spotless { java { } }` alone: it adds
no step, and sets no target or encoding.

```kotlin title="build.gradle.kts"
sterling {
    format { enabled = false }
}

spotless {
    java { palantirJavaFormat() }
}

// Optional: have the gate check it.
tasks.named("stlFmtCheck") { dependsOn("spotlessCheck") }
```

`spotlessApply` formats the sources, since `stlFmt` does nothing while formatting
is off. With it on, both formatters run
([Two Java formatters in Spotless](troubleshooting.md#two-java-formatters-in-spotless)).

## What is formatted and what is left alone

- **Every source set:** `stlFmt` and `stlFmtCheck` cover every Java source set
  in the project.
- **Generated directories:** sources under any `build/generate*` directory
  (OpenAPI generators, annotation processors, Spring AOT) are left alone.
- **Spring Boot AOT:** with Spring Boot's AOT plugin applied, the `aot` and
  `aotTest` source sets are left out (see
  [Spring Boot AOT](error-prone.md#spring-boot-aot)).
- **Code generators aren't triggered:** neither task runs a generator that
  writes into a source set (such as protobuf's `generateProto`) or compiles
  anything, because Sterling sets Spotless's Java target to the source
  directories themselves. A generator that writes outside `build/generate*` has
  its output formatted, and runs only when the build needs it for something
  else.
- **Custom Spotless targets:** a `target(...)` in your build script's
  `spotless { java { } }` still wins, since Spotless runs those actions in order
  and Sterling's comes first; one set before Sterling is applied, as in a
  convention plugin, is replaced.
- **Encoding:** Java sources are read and written in `compileJava`'s
  `options.encoding`, or UTF-8 when the build sets none. An encoding set in
  your `spotless { java { } }` wins, and so does one other than UTF-8 in
  `spotless { }`.
- **Line endings:** each file keeps the line endings it has; enforce them with
  `.gitattributes` or Spotless's own `lineEndings` setting.
