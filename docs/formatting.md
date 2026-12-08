# Formatting

`stlFmt` and `stlFmtCheck` cover every source set. Sources under any
`build/generate*` directory (OpenAPI generators, annotation processors,
Spring AOT) are left alone, and with Spring Boot's AOT plugin the `aot` and
`aotTest` source sets are left out (see [Spring Boot AOT](error-prone.md#spring-boot-aot)).
Neither task runs a generator that writes into a source set, such as
protobuf's `generateProto`, or compiles anything: Sterling sets Spotless's
Java target to the source directories themselves. A `target(...)` in your
build script's `spotless { java { } }` still wins, since Spotless runs those
actions in order and Sterling's comes first; one set before Sterling is
applied, as in a convention plugin, is replaced. A generator that writes
outside `build/generate*` has its output formatted, and runs only when the
build needs it for something else.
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
by 4 (see [Reformatting](adopting.md#reformatting-and-first-findings)). It
saves nothing on code indented with tabs: google-java-format indents with
spaces in both styles, so every indented line changes. Format only what
changes there, with `format.ratchetFrom`.
