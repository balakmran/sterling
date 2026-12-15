# Annotations, placement and NullAway fixes

## Legacy annotations to swap

Match on the import, not the simple name: `NotNull` means three things.

| Found | Do |
|---|---|
| `org.springframework.lang.Nullable`, `javax.annotation.Nullable`, `javax.annotation.CheckForNull`, `jakarta.annotation.Nullable`, `org.jetbrains.annotations.Nullable`, `edu.umd.cs.findbugs.annotations.Nullable` and `CheckForNull` | Replace with `org.jspecify.annotations.Nullable`, in the position below |
| `org.springframework.lang.NonNull`, `javax.annotation.Nonnull`, `jakarta.annotation.Nonnull`, `org.jetbrains.annotations.NotNull`, `edu.umd.cs.findbugs.annotations.NonNull` | Remove: `@NullMarked` makes it the default |
| `@NonNullApi`, `@NonNullFields`, `@ParametersAreNonnullByDefault` in `package-info.java` | Replace with `@NullMarked` |
| `jakarta.validation.constraints.NotNull`, `javax.validation.constraints.NotNull` (and `NotBlank`, `NotEmpty`, `Valid`) | Leave. Bean Validation is a runtime constraint on request data, not static nullness, and removing it changes what the API accepts |
| `lombok.NonNull` | Leave: it generates a null check |
| `@Contract` (JetBrains or Spring) | Leave: NullAway reads any annotation named `Contract` |

A project may use other nullness annotations (Checker Framework, Android's
`androidx.annotation`): treat them like the first two rows. If the user's
annotation is used by a library API that callers compile against, say so in the
report; JSpecify's is recognised by NullAway and Kotlin.

Remove the import of each annotation you replaced or removed once nothing in
the file uses it, and add `org.jspecify.annotations.Nullable` where needed.
JSpecify is on `compileOnly` already (Sterling adds it), so there is no
dependency to add.

## Where `@Nullable` goes

JSpecify's `@Nullable` is a type-use annotation, so it sits on the type, after
the modifiers: `private @Nullable String note;`, `public @Nullable String
find()`, `void put(@Nullable String key)`. `stlFix` moves one that sits before
the modifiers (`@Nullable private String note`).

- **Arrays.** The legacy annotations applied to the array reference, so
  `@Nullable String[] values` becomes `String @Nullable [] values` (the array
  may be null). `@Nullable String[]` in JSpecify means the *elements* may be
  null. Varargs: `String @Nullable ... values`.
- **Qualified inner types.** After the last dot: `Outer.@Nullable Inner`,
  `Map.@Nullable Entry<K, V>`, `java.util.@Nullable List<String>`. Writing it
  before the qualifier is flagged and doesn't mean what it says.
- **Generics.** `List<@Nullable String>` holds nulls; `@Nullable List<String>`
  is a list that may be null. Nullness of type arguments is checked only with
  `nullAway.jspecifyMode` (`STRICT`), but say what you mean now.
- **Overrides** don't inherit nullness: repeat the `@Nullable` on an override
  or an implementation.

## Resolving NullAway findings

After `java scripts/Outcomes.java stlLint --continue`, read the module's findings
file; each `NullAway` finding names the file, relative to the module, and the
line. The usual causes after marking:

- A method returns null on some path, or a field starts null: make the return
  type or field `@Nullable`, then check the callers. That is a signature change
  in a public API when the method is public: list it in the report.
- A `@Nullable` value is dereferenced or passed on: check it first
  (`if (x == null) ...`), or restructure so it can't be null. Don't add a check
  where the value can't be null: fix the annotation that says it can.
- A non-null field isn't initialised in every constructor, or `@Autowired` or
  setter injection fills it: assign it in the constructor (and make it `final`)
  when that is a small change; otherwise the narrow suppression below.
- A JPA `@Entity`: a generated `@Id` is `@Nullable` until it is persisted
  (`private @Nullable Long id;`); a field the provider sets through reflection
  and no constructor assigns gets `@SuppressWarnings("NullAway.Init")` on the
  field, with a comment saying the provider sets it. Don't make every column
  `@Nullable`.
- A finding in `src/test/java`, in a package of the same name: marking a
  package marks its tests too. A test that dereferences a `@Nullable` result
  checks it first (`assertThat(x).isNotNull()` counts, as does
  `Objects.requireNonNull(x)`). Change nothing else about the test.
- A call into a library or an unmarked package that returns null: NullAway
  reports it only in JSpecify mode (`STRICT`) or with
  `AcknowledgeRestrictiveAnnotations`. Check the value.

Suppress only for a finding that is wrong (the cases in `docs/nullaway.md`
of the Sterling repository, "NullAway with Spring": a field set by
`afterPropertiesSet()`, a lambda, reflection, a map key known to be present),
with `@SuppressWarnings("NullAway")` or `"NullAway.Init"` on the smallest scope
and a comment on the line above giving the reason. Never `@NullUnmarked` on a
class or a package to be rid of findings: that is the user's decision, and
only for a package they name, so offer it in the report with the count of
findings that stopped it.

A `[RequireExplicitNullMarking]` finding means a class sits in a package that
isn't marked: mark the package, or in the default package annotate the class.
