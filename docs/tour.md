# A tour of Sterling

This tour runs Sterling on a small billing service with the kind of bugs that
pass code review and a green test run, then show up in production. You'll see
what each tool reports and why, tune it in the `sterling { }` block, and hand
the findings to a coding agent.

The output below is real, from Sterling 0.14.0 on Java 25, <!-- x-release-please-version -->
with paths shortened.

## The project

The build applies only `java` and Sterling:

<!-- x-release-please-start-version -->
```kotlin title="build.gradle.kts"
plugins {
    java
    id("dev.balakmran.sterling") version "0.14.0"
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

There are eight bugs in those two classes.

## What Sterling will check

`stlInfo` prints the resolved configuration, with each tool's version and how
strict the profile makes it.

```console
$ ./gradlew -q stlInfo
Sterling 0.14.0
Project:              billing
Profile:              STANDARD
Gate wired to check:  yes
Daemon JVM:           25
Java toolchain:       25
Formatting:           on   (google-java-format 2.0.0 via Spotless 8.12.0)
Error Prone:          on   (2.54.0; warnings are not errors)
NullAway:             on   (0.14.4; JSpecify 1.0.1; @NullMarked code only; 1 of 2 main packages @NullMarked)
SpotBugs:             on   (4.10.5; effort default; medium confidence and up)
Coverage:             on   (JaCoCo 0.8.16; instruction >= 80%, branch >= 70%; test)
```

That's five tools and one gate on `check`, without any configuration yet.

`stlCheck` runs every enabled check, and `./gradlew build` runs it through
`check`. Add `--continue` so that a compile error doesn't stop the checks that
don't need compiled code:

```bash
./gradlew stlCheck --continue
```

Here's what each tool finds in this project:

| Tool | Sterling task | Finds here |
|---|---|---|
| google-java-format | `stlFmt`, `stlFmtCheck` | A leftover import and a line wrapped by hand |
| Error Prone | `stlLint` | A week-year date pattern, a lost `BigDecimal` sum, a `Set<Long>` searched for a `String`, a shared `SimpleDateFormat`, and the platform charset |
| NullAway | `stlLint` | `Map.get` with an unknown promo code |
| SpotBugs | `stlBugs` | A stream that is never closed, and the shared `SimpleDateFormat` again, from the bytecode |
| JaCoCo | `stlCov` | No tests for pricing or the report, with 18% covered |

## google-java-format

`stlFmtCheck` fails on any file google-java-format would change, and shows the
diff. Here, the test still has an import from an earlier draft, and it wraps a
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

`./gradlew stlFmt` fixes both, so nobody has to comment on formatting in a
review. `stlCheck` never rewrites a file, because every task either changes
sources or verifies them.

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

Error Prone runs inside `javac`, so its errors fail the compile before any test
runs. It finds three errors in `InvoiceService`:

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

- **`YYYY` is the week-based year.** The test passes in June. On December 28,
  2026, the invoice number reads `INV-2027-12-28`, a year in the future, so
  invoices are sorted and filed under the wrong year.
- **`BigDecimal` is immutable.** `total.add(...)` returns the new sum, and the
  code throws it away, so every order's subtotal is zero.
- **A `Set<Long>` never contains a `String`.** `isTaxExempt` always returns
  `false`, so exempt customers are charged tax.

It also reports two kinds of warning in `ReportExporter`:

```console
ReportExporter.java:11: warning: [DateFormatConstant] DateFormat is not thread-safe, and should not be used as a constant field.
  private static final SimpleDateFormat TIMESTAMP = new SimpleDateFormat("yyyy-MM-dd HH:mm");
                                        ^
ReportExporter.java:20: warning: [DefaultCharset] Implicit use of the platform default charset, which can result in differing behaviour between JVM executions or incorrect behavior if the encoding of the data source doesn't match expectations.
    return report.getBytes();
                          ^
  Did you mean 'return report.getBytes(UTF_8);'?
```

Warnings don't fail the build in `STANDARD`, but they do in `STRICT`.

`stlFix` applies Error Prone's suggested fixes for the checks in `patchChecks`,
then formats the code. Because it changes code, it's never part of `stlCheck`.
With `DefaultCharset` added to `patchChecks`:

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

The three errors depend on what the code was meant to do, so `stlFix` leaves
them for a person or an agent.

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

NullAway only checks code marked with JSpecify's `@NullMarked`, so you can adopt
it one package at a time. Here, the billing package is marked:

```java title="package-info.java"
@NullMarked
package com.example.billing;
```

`stlInfo` counts the marked packages (`1 of 2 main packages @NullMarked`).
NullAway knows that `Map.get` returns `null` for a missing key, so a mistyped
promo code fails the compile instead of returning a 500 in production:

```console
$ ./gradlew stlLint
InvoiceService.java:33: error: [NullAway] dereferenced expression 'discountsByCode.get(promoCode)' is @Nullable
    return discountsByCode.get(promoCode).min(BigDecimal.ONE);
                                         ^
```

To fix it, use `discountsByCode.getOrDefault(promoCode, BigDecimal.ZERO)`, or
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

Once the code compiles, SpotBugs analyzes the bytecode and finds bugs that
source-level checks miss. Sterling prints the file and line of each finding, so
you don't have to open an HTML report:

```console
$ ./gradlew stlBugs
> Task :spotbugsMain FAILED
> Task :stlBugsSummary
ReportExporter.java:25 [SpotBugs:OBL_UNSATISFIED_OBLIGATION] com.example.export.ReportExporter.firstLine(String) may fail to clean up java.io.InputStream
ReportExporter.java:25 [SpotBugs:OS_OPEN_STREAM] com.example.export.ReportExporter.firstLine(String) may fail to close stream
ReportExporter.java:15 [SpotBugs:STCAL_INVOKE_ON_STATIC_DATE_FORMAT_INSTANCE] Call to method of static java.text.DateFormat in com.example.export.ReportExporter.header(Date)
```

- **The stream is never closed.** Every call leaks a file handle, until the
  service hits its limit and can't open any more files. Use
  `try (InputStream in = ...)` instead.
- **`SimpleDateFormat` keeps state between calls.** Two requests that format at
  the same time can get each other's dates, or garbage. Use a
  `DateTimeFormatter`, which is immutable.

[Reading Sterling's output](tools.md#reading-sterlings-output) shows how to turn
these lines into annotations on a pull request.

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

The only test checks the invoice number, so no test ever ran the code that
handles money. That's how the lost `BigDecimal` sum got this far. `stlCov` fails
when coverage is below the thresholds, and lists the files with the most missed
code:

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

The HTML report is in `build/reports/jacoco/test/html/`. If an existing codebase
is far below the thresholds, `newCodeFrom` applies them only to the lines a
branch changes.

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

The sections above show each tool's settings. Defaults come from the profile, so
you only set what you want to change, and most builds set nothing.
[Configuration](configuration.md#settings) lists them all.

### Turning tools off

Each tool has an `enabled` flag. A tool that's off doesn't run, and Gradle
doesn't download its artifacts. `stlCheck` still runs the tests:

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
> Task :stlBugs UP-TO-DATE
> Task :stlCov UP-TO-DATE
> Task :stlFmtCheck UP-TO-DATE
> Task :stlToolchainCheck
> Task :compileJava
> Task :compileTestJava
> Task :stlLint UP-TO-DATE
> Task :stlFindings
> Task :test
> Task :stlCheck
BUILD SUCCESSFUL
```

Sterling adds JSpecify only while NullAway is on. With it off, code that uses
`@NullMarked` or `@Nullable` needs its own
`compileOnly("org.jspecify:jspecify:1.0.1")`.

### One setting for strictness

The [profile](configuration.md#profile-defaults) changes how strict every tool
is. You can try one for a single run without editing the build:

```console
$ ./gradlew -q stlInfo -Psterling.profile=strict
Profile:              STRICT
Error Prone:          on   (2.54.0; warnings are errors)
NullAway:             on   (0.14.4; JSpecify 1.0.1; @NullMarked code only; JSpecify mode; 1 of 2 main packages @NullMarked)
SpotBugs:             on   (4.10.5; effort max; medium confidence and up)
Coverage:             on   (JaCoCo 0.8.16; instruction >= 95%, branch >= 85%; test)
```

To keep it, put `sterling.profile=strict` in `gradle.properties` or
`profile = Profile.STRICT` in the block. Any setting you set yourself still
overrides the profile.

## Hand it to a coding agent

The [agent plugin](agents.md) teaches Claude Code, GitHub Copilot, and Codex to
run the same gate. In Claude Code, install it once:

```bash
claude plugin marketplace add balakmran/agent-plugins
claude plugin install sterling@balakmran
```

Then ask in plain words, from this project:

> Fix the Sterling findings.

The `fix-findings` skill runs `stlCheck` and applies `stlFix` first. It then
works through the rest in rounds: the NullAway and Error Prone errors, the
SpotBugs finding, tests until coverage passes, and formatting. Each tool gets
its own commit, so the changes are easy to review. The skill suppresses a
finding only as a last resort, with a reason, and never lowers a threshold.

In a project that doesn't use Sterling yet:

> Add Sterling to this project.

The `adopt` skill adds the plugin, makes one reformat commit that `git blame`
skips, and removes the project's existing Spotless, SpotBugs, or NullAway setup.
It then sets coverage thresholds from what the tests measure today and adds a
pre-commit hook. If Gradle is older than 9.0 or the JDK is older than 21, it
stops with a clear message.

When the agent writes new Java in a Sterling project, the `conventions` skill
loads automatically, so the code passes the gate the first time. The `fix-cves`
skill [bumps vulnerable dependencies](vulnerabilities.md) and keeps a bump only
if the gate passes. None of the skills push or open pull requests. Each one ends
with a report of what it ran and committed.

## Trying it on your own project

On a real codebase, the first run reports hundreds of findings instead of eight.
That's expected, and you don't have to fix them all on day one.

If you use an agent, ask it to "add Sterling to this project". The `adopt` skill
does the steps below as reviewable commits.

If you do it by hand, use one pull request per step and keep `main` green
throughout:

1. **Start on `LENIENT`.** Put `sterling.profile=lenient` in
   `gradle.properties`. The tools run only when you ask, `check` doesn't run the
   gate, and errors are reported as warnings, so nothing new fails `build`. Run
   `./gradlew stlCheck --continue` to see where you're starting from.
2. **Reformat once.** Run `./gradlew stlFmt` in a separate commit, and configure
   `git blame` to skip it.
3. **Clear the Error Prone findings.** Run `./gradlew stlFix` first and fix the
   rest by hand, or turn off a check with `disable(...)` while you work through
   it.
   Or skip this step: with `sterling.newCodeFrom=origin/main` in
   `gradle.properties`, only findings on [code you
   change](adopting.md#gate-only-new-code) fail.
4. **Switch to `STANDARD`.** Remove the `sterling.profile` property. Set
   `coverage.newCodeFrom = "origin/main"` so the thresholds apply only to new
   code, and take a [SpotBugs baseline](spotbugs.md#spotbugs-baseline) so only
   new findings fail.
5. **Mark packages `@NullMarked`, a few at a time.** Start with leaf packages
   and fix what NullAway reports. `stlInfo` shows how many are done.

[Adopting Sterling](adopting.md) covers each step in detail, along with
multi-module builds, Spring Boot, and a pre-push hook.

## Where next

- [Adopting Sterling](adopting.md) covers existing codebases.
- [The example Spring Boot 4
  service](https://github.com/balakmran/sterling-example-spring-boot) uses
  Sterling with Lombok, MapStruct, OpenAPI-generated code, and integration
  tests, and has a demo that breaks the code for each tool.
- [Configuration](configuration.md) lists every setting and profile default.
- [Tasks](tasks.md) lists every `stl*` task.
- [Using Sterling with a coding agent](agents.md) covers Copilot, Codex, and
  every skill.
