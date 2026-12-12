# Sterling in plain Gradle

Sterling is configuration, not machinery: each tool it runs is the tool's own
Gradle plugin, set up the way the build scripts below do. If you outgrow
Sterling, or want to see what it does, this is what to copy. Anything you
configure the same way in your own build wins over Sterling's, so you can also
keep Sterling and override one piece.

What Sterling adds beyond these scripts is small: the `stl*` tasks that tie them
together, leaving generated sources out of every tool, the console summaries,
the problems report and the [findings file](tools.md#the-findings-file),
`stlFix`, `stlBugsBaseline`, `stlInfo`, and the profile that picks the
defaults. The settings below are `STANDARD`'s.

## Formatting

```kotlin title="build.gradle.kts"
plugins { id("com.diffplug.spotless") version "8.12.0" }

spotless {
    isEnforceCheck = false                     // only your gate runs it, not check
    lineEndings = com.diffplug.spotless.LineEnding.PRESERVE
    java {
        googleJavaFormat("2.0.0")              // .aosp() for 4-space indentation
        targetExclude("**/build/generate*/**")
        // ratchetFrom("origin/main")
    }
}
```

`stlFmt` is `spotlessApply` and `stlFmtCheck` is `spotlessCheck`.

## Error Prone and NullAway

```kotlin title="build.gradle.kts"
plugins { id("net.ltgt.errorprone") version "5.2.0" }

dependencies {
    errorprone("com.google.errorprone:error_prone_core:2.53.0")
    errorprone("com.uber.nullaway:nullaway:0.14.4")
}

// Every source set, so @NullMarked code in a test suite or test fixtures compiles too.
sourceSets.configureEach {
    dependencies.add(compileOnlyConfigurationName, "org.jspecify:jspecify:1.0.1")
}

tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        disableWarningsInGeneratedCode = true
        excludedPaths = ".*[/\\\\]build[/\\\\]generate[^/\\\\]*[/\\\\].*"
        check("NullAway", net.ltgt.gradle.errorprone.CheckSeverity.ERROR)
        option("NullAway:OnlyNullMarked", "true")
        option("NullAway:CheckContracts", "true")
        option("NullAway:HandleTestAssertionLibraries", "true")
        // option("NullAway:JSpecifyMode", "true")   // STRICT
        // allErrorsAsWarnings = true                // LENIENT
    }
    // options.compilerArgs.add("-Werror")           // STRICT; hides Error Prone's findings
}

// nullAway.requireExplicitNullMarking, once every main package is marked.
tasks.named<JavaCompile>("compileJava") {
    options.errorprone.check("RequireExplicitNullMarking", net.ltgt.gradle.errorprone.CheckSeverity.ERROR)
}
```

`RequireExplicitNullMarking` is in NullAway's jar, so name it only while NullAway is on
the `errorprone` configuration, and only on `compileJava`: on a test source set it
demands a `package-info.java` there. Give it `CheckSeverity.WARN` where
`allErrorsAsWarnings` is on, since an explicit `ERROR` overrides that.

`stlLint` is the `compile…Java` task of every source set (`compileJava`, `compileTestJava`,
`compileIntegrationTestJava` and so on). With Spring Boot's `org.springframework.boot.aot`
plugin it leaves out `aot` and `aotTest`, which compile code that `processAot` generates and
Error Prone skips: an aggregate that lists their compile tasks runs `processAot` and
`processTestAot`. `stlFmt` leaves them out of Spotless's `target` for the same reason.

`LENIENT` also sets NullAway to a warning (an explicit `ERROR` overrides `allErrorsAsWarnings`).
Every profile passes `-Xmaxwarns 10000 -Xmaxerrs 10000`, since javac stops printing after 100
of each.

Sterling also keeps Error Prone loaded between compiles, with [a javac plugin of its
own](error-prone.md#kept-loaded-between-compiles). No setting does that in plain Gradle.

## SpotBugs

```kotlin title="build.gradle.kts"
plugins { id("com.github.spotbugs") version "6.5.15" }   // Sterling uses the -base plugin

spotbugs {
    toolVersion = "4.10.5"
    effort = com.github.spotbugs.snom.Effort.DEFAULT        // MAX in STRICT
    reportLevel = com.github.spotbugs.snom.Confidence.MEDIUM
    // baselineFile = file("config/spotbugs/baseline.xml")
    jvmArgs = listOf("-Djava.awt.headless=true", "-XX:CICompilerCount=3")   // headless, fewer JIT threads
}

tasks.spotbugsMain {
    excludeFilter = file("config/spotbugs-exclude.xml")   // see below
    reports {
        create("html") { required = true }
        create("xml") { required = true }
        create("sarif") { required = true }
    }
}
// Test classes aren't analysed, nor Spring Boot AOT's generated ones.
tasks.spotbugsTest { enabled = false }
tasks.matching { it.name.startsWith("spotbugsAot") }.configureEach { enabled = false }
```

Sterling uses `com.github.spotbugs-base` and registers `spotbugsMain` itself, so
SpotBugs never attaches to `check` on its own; the full plugin does, which is
why the two can't be applied together. Its default exclude filter:

```xml
<FindBugsFilter>
  <!-- Spring constructor injection and records store and return mutable fields. -->
  <Match><Bug pattern="EI_EXPOSE_REP,EI_EXPOSE_REP2"/></Match>
  <!-- Throwing from a constructor only matters for finalizer attacks. -->
  <Match><Bug pattern="CT_CONSTRUCTOR_THROW"/></Match>
</FindBugsFilter>
```

Sterling also adds a `<Match>` for every class compiled from generated sources
(source directories under `build/generate*`, and annotation processors'
output). Copy that if you use code generators; `stlGeneratedClasses` writes the
list to `build/sterling/generated-classes.txt`.

## Coverage

```kotlin title="build.gradle.kts"
plugins { jacoco }

jacoco { toolVersion = "0.8.16" }

// Your own packages: without this, JaCoCo instruments every library the tests load.
tasks.withType<Test>().configureEach {
    extensions.configure<JacocoTaskExtension> { includes = listOf("com.example.*") }
}

tasks.jacocoTestReport {
    reports {
        xml.required = true
        html.required = true
    }
}

tasks.jacocoTestCoverageVerification {
    violationRules {
        rule {
            limit { counter = "INSTRUCTION"; value = "COVEREDRATIO"; minimum = "0.80".toBigDecimal() }
            limit { counter = "BRANCH"; value = "COVEREDRATIO"; minimum = "0.70".toBigDecimal() }
        }
    }
}
```

`stlCov` runs every `Test` task, then the report and the verification. JaCoCo skips
the verification when no test ran; Sterling runs it, so code without tests fails.
Sterling counts every test task (an `integrationTest` suite too), leaves out the
generated classes above and, with the Spring Boot plugin, the application's main
class, attaches the JaCoCo agent only while coverage is on, and reads the packages to
instrument from the test classpath. Thresholds are 80% and 70% in `STANDARD`, 95% and
85% in `STRICT`.

`sterlingTestedBy` adds another module's execution data. In plain Gradle, publish the
`.exec` files in a consumable configuration of the testing module, and add them to
`executionData` in the tested one. The variants Gradle's `jacoco` plugin publishes are
one per test suite, so a module with two suites is ambiguous.

`coverage.newCodeFrom` has no counterpart in plain Gradle: JaCoCo's rules apply to
the whole project, a package or a class, not to the lines a branch changed. The
nearest plugin is [Delta Coverage](https://github.com/gw-kit/delta-coverage-plugin),
which reads the same git diff and applies rules to it; it has to be applied to the
root project and adds its own dependencies to the build's classpath, which is why
Sterling reads git itself.

## The gate

```kotlin title="build.gradle.kts"
tasks.register("stlCheck") {
    dependsOn(tasks.withType<Test>(),
              "spotlessCheck", "compileJava", "compileTestJava", // and every other source set's
              "spotbugsMain",
              "jacocoTestCoverageVerification")
}
tasks.named("check") { dependsOn("stlCheck") }
```

`stlFix` has no plain-Gradle equivalent worth copying: it runs the compilations
with `-XepPatchChecks:...` and `-XepPatchLocation:IN_PLACE`, never cached, then
`spotlessApply`.
