# A tour of Sterling

A small billing service with the kind of bugs that pass code review and a
green test run, then show up in production. Run the gate, see what each tool
reports and why, tune it in the `sterling { }` block, then hand the findings
to a coding agent. The output below is real, from Sterling 0.9.0 on Java 25, <!-- x-release-please-version -->
with paths shortened.

## The project

The build applies `java` and Sterling, and nothing else:

<!-- x-release-please-start-version -->
```kotlin title="build.gradle.kts"
plugins {
    java
    id("dev.balakmran.sterling") version "0.9.0"
}

repositories { mavenCentral() }

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }
```
<!-- x-release-please-end -->

`InvoiceService` prices orders and numbers invoices. Its package is marked
`@NullMarked`, so NullAway checks it:

```java title="InvoiceService.java"
public final class InvoiceService {
  private static final DateTimeFormatter INVOICE_DATE = DateTimeFormatter.ofPattern("YYYY-MM-dd");

  private final Map<String, BigDecimal> discountsByCode;
  private final Set<Long> taxExemptCustomers;

  // constructor ...

  /** The order's total before tax. */
  public BigDecimal subtotal(List<LineItem> items) {
    BigDecimal total = BigDecimal.ZERO;
    for (LineItem item : items) {
      total.add(item.price().multiply(BigDecimal.valueOf(item.quantity())));
    }
    return total;
  }

  /** The discount for a promo code, as a fraction of the subtotal. */
  public BigDecimal discount(String promoCode) {
    return discountsByCode.get(promoCode).min(BigDecimal.ONE);
  }

  /** Whether the customer pays no tax. */
  public boolean isTaxExempt(String customerId) {
    return taxExemptCustomers.contains(customerId);
  }

  /** The invoice number for an order placed on a date. */
  public String invoiceNumber(long orderId, LocalDate placedOn) {
    return "INV-" + INVOICE_DATE.format(placedOn) + "-" + orderId;
  }
}
```

`ReportExporter` writes and reads the daily sales report:

```java title="ReportExporter.java"
public class ReportExporter {
  private static final SimpleDateFormat TIMESTAMP = new SimpleDateFormat("yyyy-MM-dd HH:mm");

  /** A header line stamped with the time the report was made. */
  public String header(Date generatedAt) {
    return "Sales report, generated " + TIMESTAMP.format(generatedAt);
  }

  /** The report's bytes, ready to upload. */
  public byte[] encode(String report) {
    return report.getBytes();
  }

  /** The first line of a report on disk. */
  public String firstLine(String path) throws IOException {
    InputStream in = new FileInputStream(path);
    byte[] buffer = new byte[256];
    int read = in.read(buffer);
    return new String(buffer, 0, Math.max(read, 0));
  }
}
```

It compiles, and its one test passes:

```java title="InvoiceServiceTest.java"
@Test
void numbersInvoicesByDate() {
  assertThat(service.invoiceNumber(42, LocalDate.of(2026, 6, 1)))
      .isEqualTo("INV-2026-06-01-42");
}
```

Look again: there are eight bugs in those two classes.

## What Sterling will check

`stlInfo` prints the resolved configuration: every tool, its version and how
strict the profile makes it.

```console
$ ./gradlew -q stlInfo
Sterling 0.9.0
Project:              billing
Profile:              STANDARD
Gate wired to check:  yes
Daemon JVM:           25
Java toolchain:       25
Formatting:           on   (google-java-format 2.0.0 via Spotless 8.12.0)
Error Prone:          on   (2.53.0; warnings are not errors)
NullAway:             on   (0.14.4; JSpecify 1.0.1; @NullMarked code only; 1 of 2 main packages @NullMarked)
SpotBugs:             on   (4.10.5; effort default; medium confidence and up)
Coverage:             on   (JaCoCo 0.8.16; instruction >= 80%, branch >= 70%; test)
```

Five tools at versions tested together, one gate on `check`, and no
configuration written yet.

`stlCheck` runs every enabled check, and `./gradlew build` runs it too,
through `check`. `--continue` lets the checks that don't depend on compiling
finish:

```bash
./gradlew stlCheck --continue
```

What each tool finds, in the order of the table on the [home page](index.md):

| Tool | Sterling task | Finds here |
|---|---|---|
| google-java-format | `stlFmt`, `stlFmtCheck` | A leftover import; a line wrapped by hand |
| Error Prone | `stlLint` | Week-year date pattern; a lost `BigDecimal` sum; a `Set<Long>` searched for a `String`; a shared `SimpleDateFormat`; the platform charset |
| NullAway | `stlLint` | `Map.get` for an unknown promo code |
| SpotBugs | `stlBugs` | A stream never closed; the shared `SimpleDateFormat`, from the bytecode |
| JaCoCo | `stlCov` | Pricing and the report untested: 18% covered |

## google-java-format

`stlFmtCheck` fails on any file google-java-format would change, and shows
the diff. Here, the test kept an import from an earlier draft and wraps a
line that fits in 100 columns:

```console
$ ./gradlew stlFmtCheck
> Task :spotlessJavaCheck FAILED
      src/test/java/com/example/billing/InvoiceServiceTest.java
```

```diff
 import·static·org.assertj.core.api.Assertions.assertThat;

-import·java.math.BigDecimal;
 import·java.time.LocalDate;
```

`./gradlew stlFmt` fixes both. Formatting is never a review comment again,
and a task either changes sources or verifies them, never both, so
`stlCheck` never rewrites a file.

```kotlin title="build.gradle.kts"
sterling {
    format {
        enabled = true                      // false: no stlFmtCheck in the gate
        style = FormatSettings.Style.AOSP   // GOOGLE (2 spaces, the default) | AOSP (4 spaces)
        ratchetFrom = "origin/main"         // only files changed since this ref
    }
}
```

## Error Prone

Error Prone runs inside `javac`, so its errors fail the compile, before any
test runs. Three errors in `InvoiceService`:

```console
$ ./gradlew stlLint
InvoiceService.java:12: error: [MisusedWeekYear] Use of "YYYY" (week year) in a date pattern without "ww" (week in year). You probably meant to use "yyyy" (year) instead.
  private static final DateTimeFormatter INVOICE_DATE = DateTimeFormatter.ofPattern("YYYY-MM-dd");
                                                                                   ^
  Did you mean 'private static final DateTimeFormatter INVOICE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");'?
InvoiceService.java:26: error: [ReturnValueIgnored] Return value of 'add' must be used
      total.add(item.price().multiply(BigDecimal.valueOf(item.quantity())));
               ^
  Did you mean 'total = total.add(item.price().multiply(BigDecimal.valueOf(item.quantity())));'?
InvoiceService.java:38: error: [CollectionIncompatibleType] Argument 'customerId' should not be passed to this method; its type String is not compatible with its collection's type argument Long
    return taxExemptCustomers.contains(customerId);
                                      ^
```

- **`YYYY` is the week-based year.** The test passes in June. On 28 December
  2026 the invoice number reads `INV-2027-12-28`, a year in the future, and
  invoices sort and file under the wrong year.
- **`BigDecimal` is immutable.** `total.add(...)` returns the new sum and
  throws it away, so every order's subtotal is zero.
- **A `Set<Long>` never contains a `String`.** `isTaxExempt` is always
  `false`, so exempt customers are charged tax.

And two kinds of warning in `ReportExporter`:

```console
ReportExporter.java:11: warning: [DateFormatConstant] DateFormat is not thread-safe, and should not be used as a constant field.
  private static final SimpleDateFormat TIMESTAMP = new SimpleDateFormat("yyyy-MM-dd HH:mm");
                                        ^
ReportExporter.java:20: warning: [DefaultCharset] Implicit use of the platform default charset, which can result in differing behaviour between JVM executions or incorrect behavior if the encoding of the data source doesn't match expectations.
    return report.getBytes();
                          ^
  Did you mean 'return report.getBytes(UTF_8);'?
```

Warnings don't fail the build at `STANDARD`, and do at `STRICT`.

`stlFix` applies Error Prone's suggested fixes for the checks in
`patchChecks`, then formats. It changes code, so it's never part of
`stlCheck`. With `DefaultCharset` added to them:

```diff
$ ./gradlew stlFix
$ git diff
+import static java.nio.charset.StandardCharsets.UTF_8;
+
...
-    return report.getBytes();
+    return report.getBytes(UTF_8);
...
-    return new String(buffer, 0, Math.max(read, 0));
+    return new String(buffer, 0, Math.max(read, 0), UTF_8);
```

The three errors need a decision about intent, so they're left to a person
or an agent.

```kotlin title="build.gradle.kts"
sterling {
    errorProne {
        enabled = true                      // false: also turns NullAway off
        warningsAsErrors = true             // warnings fail; true in STRICT
        disable("UnusedVariable")           // turn single checks off by name
        patchChecks.add("DefaultCharset")   // stlFix patches this too
    }
}
```

## NullAway

NullAway checks only code that opts in with JSpecify's `@NullMarked`, so a
project adopts it a package at a time. Here, the billing package is marked:

```java title="package-info.java"
@NullMarked
package com.example.billing;
```

`stlInfo` counts the marked packages (`1 of 2 main packages @NullMarked`).
NullAway knows `Map.get` returns `null` for a missing key, so a mistyped promo
code fails the compile instead of returning a 500 in production:

```console
$ ./gradlew stlLint
InvoiceService.java:33: error: [NullAway] dereferenced expression 'discountsByCode.get(promoCode)' is @Nullable
    return discountsByCode.get(promoCode).min(BigDecimal.ONE);
                                         ^
```

The fix: `discountsByCode.getOrDefault(promoCode, BigDecimal.ZERO)`, or
reject unknown codes before they get here.

```kotlin title="build.gradle.kts"
sterling {
    nullAway {
        enabled = true                      // false: Error Prone without NullAway
        jspecifyMode = true                 // also checks generics, arrays, varargs; true in STRICT
    }
}
```

## SpotBugs

Once the code compiles, SpotBugs analyses the bytecode, and finds what
source-level checks miss. Sterling sums up its findings with a file and line
for each, instead of a link to an HTML report:

```console
$ ./gradlew stlBugs
> Task :spotbugsMain FAILED
> Task :stlBugsSummary
ReportExporter.java:25 [SpotBugs:OBL_UNSATISFIED_OBLIGATION] com.example.export.ReportExporter.firstLine(String) may fail to clean up java.io.InputStream
ReportExporter.java:25 [SpotBugs:OS_OPEN_STREAM] com.example.export.ReportExporter.firstLine(String) may fail to close stream
ReportExporter.java:15 [SpotBugs:STCAL_INVOKE_ON_STATIC_DATE_FORMAT_INSTANCE] Call to method of static java.text.DateFormat in com.example.export.ReportExporter.header(Date)
```

- **The stream is never closed.** Every call leaks a file handle, until the
  service hits its limit and stops opening files. The fix is
  `try (InputStream in = ...)`.
- **`SimpleDateFormat` keeps state between calls.** Two requests formatting
  at once can get each other's dates, or garbage. The fix is a
  `DateTimeFormatter`, which is immutable.

The same lines can become annotations on a pull request; see
[Reading Sterling's output](tools.md#reading-sterlings-output).

```kotlin title="build.gradle.kts"
sterling {
    spotbugs {
        enabled = true                                     // false in LENIENT
        effort = SpotbugsSettings.Effort.MAX               // MIN | LESS | DEFAULT | MORE | MAX
        reportLevel = SpotbugsSettings.Confidence.HIGH     // LOW | MEDIUM | HIGH
        excludeFilter = file("config/spotbugs-exclude.xml") // added to Sterling's own filter
        baselineFile = file("config/spotbugs/baseline.xml") // existing findings don't fail the gate
    }
}
```

## JaCoCo

The one test checks the invoice number, so the code that handles money was
never run by a test. That's how the lost `BigDecimal` sum got this far.
`stlCov` fails when coverage is below the thresholds, and names the files
that miss the most:

```console
$ ./gradlew stlCov
> Task :jacocoTestCoverageVerification FAILED
> Task :stlCovSummary
Coverage is below the thresholds:
  instruction: 17.5% (below minimum 80%)
  branch: 0.0% (below minimum 70%)
src/main/java/com/example/billing/InvoiceService.java [JaCoCo:INSTRUCTION] 39 of 58 missed
src/main/java/com/example/export/ReportExporter.java [JaCoCo:INSTRUCTION] 38 of 38 missed
src/main/java/com/example/billing/LineItem.java [JaCoCo:INSTRUCTION] 12 of 12 missed
src/main/java/com/example/billing/InvoiceService.java [JaCoCo:BRANCH] 2 of 2 missed
```

The HTML report is in `build/reports/jacoco/test/html/`. On an existing
codebase far below the threshold, `newCodeFrom` holds only the lines a
branch changes to it.

```kotlin title="build.gradle.kts"
sterling {
    coverage {
        enabled = true                      // false in LENIENT
        instruction = 80                    // minimum percent; 95 in STRICT
        branch = 70                         // minimum percent; 85 in STRICT
        newCodeFrom = "origin/main"         // thresholds apply to lines changed since this ref
        testTasks = setOf("test")           // default: every Test task
        excludes.add("com/example/Legacy*") // class files to leave out
    }
}
```

## Tuning the gate

Each tool's section above shows its own settings. Every setting defaults from
the profile, so a build sets only what it wants to change, and most set
nothing. All of them, with each profile's defaults, are in
[Configuration](configuration.md#settings).

### Turning tools off

Each tool has an `enabled` flag. A tool that's off doesn't run, and its
artifacts aren't even downloaded. `stlCheck` still runs the tests:

```kotlin title="build.gradle.kts"
sterling {
    format { enabled = false }
    errorProne { enabled = false }
    nullAway { enabled = false }
    spotbugs { enabled = false }
    coverage { enabled = false }
}
```

```console
$ ./gradlew -q stlInfo
Formatting:           off
Error Prone:          off
NullAway:             off
SpotBugs:             off
Coverage:             off

$ ./gradlew stlCheck
> Task :stlCov UP-TO-DATE
> Task :stlFmtCheck UP-TO-DATE
> Task :stlLint UP-TO-DATE
> Task :stlBugs UP-TO-DATE
> Task :stlToolchainCheck
> Task :compileJava
> Task :compileTestJava
> Task :test
> Task :stlCheck
> Task :stlFindings
BUILD SUCCESSFUL
```

### One setting for strictness

The [profile](configuration.md#profile-defaults) moves every tool at once.
Try it for one run without editing the build:

```console
$ ./gradlew -q stlInfo -Psterling.profile=strict
Profile:              STRICT
Error Prone:          on   (2.53.0; warnings are errors)
NullAway:             on   (0.14.4; JSpecify 1.0.1; @NullMarked code only; JSpecify mode; 1 of 2 main packages @NullMarked)
SpotBugs:             on   (4.10.5; effort max; medium confidence and up)
Coverage:             on   (JaCoCo 0.8.16; instruction >= 95%, branch >= 85%; test)
```

To keep it, put `sterling.profile=strict` in `gradle.properties` or
`profile = Profile.STRICT` in the block. A setting set on its own still wins
over the profile.

## Hand it to a coding agent

The [agent plugin](agents.md) teaches Claude Code, GitHub Copilot and Codex
to run the same gate. Install it once:

```bash
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran
```

Then ask in plain words, in this project:

> Fix the Sterling findings.

The `fix-findings` skill runs `stlCheck`, applies `stlFix` first,
then works through the rest in rounds: the NullAway and Error Prone errors,
the SpotBugs finding, tests until coverage passes, then formatting. Each tool
gets its own commit, so the history reads like a review. It suppresses a
finding only as a last resort, with a reason, and never lowers a threshold.

In a project that doesn't use Sterling yet:

> Add Sterling to this project.

The `adopt` skill adds the plugin, makes one reformat commit hidden
from `git blame`, removes the project's own Spotless, SpotBugs or NullAway
setup, sets coverage thresholds from what the tests measure today, and adds a
pre-commit hook. It stops with a clear message on Gradle below 9.0 or a JDK
below 21.

While the agent writes new Java in a Sterling project, the `conventions` skill
loads on its own, so the code passes the gate the first time. And `fix-cves`
[bumps vulnerable dependencies](vulnerabilities.md), keeping each bump only if
the gate passes. None of the skills push or open pull requests: each ends with
a report of what it ran and committed.

## Trying it on your own project

On a real codebase, the first run reports hundreds of findings, not eight.
That's expected, and none of them has to block anyone on day one.

**With an agent,** ask it to "add Sterling to this project". The
`adopt` skill does the steps below as reviewable commits.

**By hand,** one pull request per step, with `main` green throughout:

1. **Start on `LENIENT`.** Put `sterling.profile=lenient` in
   `gradle.properties`. The tools run when you ask, `check` doesn't run the
   gate, and errors are reported as warnings, so nothing new fails `build`.
   Run `./gradlew stlCheck --continue` to see what you're starting from.
2. **Reformat once.** `./gradlew stlFmt` in a commit of its own, which
   `git blame` is told to skip.
3. **Clear Error Prone's findings.** `./gradlew stlFix` first, then the rest
   by hand, or `disable(...)` a check by name while you work through it.
4. **Switch to `STANDARD`.** Remove the property. Set
   `coverage.newCodeFrom = "origin/main"` so the thresholds apply to new code
   only, and take a [SpotBugs baseline](spotbugs.md#spotbugs-baseline) so only new
   findings fail.
5. **Mark packages `@NullMarked`, a few at a time,** leaf packages first, and
   fix what NullAway reports. `stlInfo` counts how far you've got.

[Adopting Sterling](adopting.md) covers each step in detail, with
multi-module builds, Spring Boot and a pre-push hook.

## Where next

- [Adopting Sterling](adopting.md) for an existing codebase.
- [The example Spring Boot 4 service](https://github.com/balakmran/sterling-example-spring-boot) for Sterling on a
  service with Lombok, MapStruct, OpenAPI-generated code and an integration
  test suite, and a demo that breaks the code for each tool.
- [Configuration](configuration.md) for every setting and profile default.
- [Tasks](tasks.md) for every `stl*` task.
- [Using Sterling with a coding agent](agents.md) for Copilot, Codex and
  every skill.
