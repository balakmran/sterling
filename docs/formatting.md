# Formatting

- **Task:** `stlFmtCheck` runs in the gate, and `stlFmt` formats the code
- **Version:** google-java-format 2.0.0, which [can't be
  changed](tools.md#using-a-different-tool-version), through Spotless 8.12.0
- **Profiles:** on in all three, in the `GOOGLE` style
- **Fixes:** `stlFmt` fixes every finding
- **Report:** `stlFmtCheck` lists the unformatted files
- **Turn off:** `sterling { format { enabled = false } }`

Sterling uses google-java-format, through Spotless, to format Java sources
according to the Google Java Style Guide:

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

You can combine `AOSP` and `ratchetFrom`:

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
> `AOSP` doesn't reduce the diff for code indented with tabs. google-java-format
> indents with spaces in both styles, so every indented line changes. Use
> `format.ratchetFrom` there to format only the files you change.

## Annotations

By default, Sterling formats annotations the way google-java-format does (Google
Java Style §4.8.5). Declaration annotations go on separate lines before the
declaration, and a single field annotation stays on the same line as the field.

Spotless's `formatAnnotations()` step is off by default. It recognizes type-use
annotations by name instead of by `@Target`, and it joined stacked Bean
Validation annotations into lines longer than 100 columns. Turn it on if your
build expects Spotless's grouping:

```kotlin title="build.gradle.kts"
sterling {
    format {
        formatAnnotations = true
    }
}
```

> [!NOTE]
> Turning on `formatAnnotations = true` makes `stlFmtCheck` fail on files
> formatted without it, until you run `stlFmt`.

## Using another formatter

To use a different Java formatter, turn Sterling's formatting off and add yours
to Spotless. Sterling then leaves `spotless { java { } }` alone, and doesn't add
a step or set a target or encoding.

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

Run `spotlessApply` to format the sources, because `stlFmt` does nothing when
Sterling's formatting is off. If you leave it on, both formatters run (see [Two
Java formatters in
Spotless](troubleshooting.md#two-java-formatters-in-spotless)).

## Which files are formatted

`stlFmt` and `stlFmtCheck` cover every Java source set in the project, with two
exceptions:

- Sources under any `build/generate*` directory, such as the output of OpenAPI
  generators, annotation processors, and Spring AOT.
- The `aot` and `aotTest` source sets, when Spring Boot's AOT plugin is applied
  (see [Spring Boot AOT](error-prone.md#spring-boot-aot)).

Neither task compiles anything or runs a generator that writes into a source
set, such as protobuf's `generateProto`, because Sterling points Spotless
directly at the source directories. If a generator writes outside
`build/generate*`, its output does get formatted, but the generator still runs
only when something else in the build needs it.

Some Spotless settings affect how files are read and written:
- **Target:** a `target(...)` in the `spotless { java { } }` block of your build
  script overrides Sterling's, because Spotless runs those actions in order and
  Sterling's comes first. A target set before Sterling is applied, as in a
  convention plugin, is replaced.
- **Encoding:** Java sources use the `options.encoding` of `compileJava`, or
  UTF-8 if the build doesn't set one. An encoding in `spotless { java { } }`
  overrides that, and so does an encoding other than UTF-8 in `spotless { }`.
- **Line endings:** each file keeps its current line endings. To enforce them,
  use `.gitattributes` or Spotless's `lineEndings` setting.
