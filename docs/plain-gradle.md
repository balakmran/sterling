# Sterling in plain Gradle

Sterling applies each tool's Gradle plugin and configures it much like the build
scripts on this page. Copy them if you outgrow Sterling, or read them to see
what it does. Anything you configure the same way in your build overrides
Sterling's, so you can also keep Sterling and override one piece.

Sterling adds a few things that these scripts don't have: the `stl*` tasks
(including `stlFix`, `stlBugsBaseline`, and `stlInfo`), the exclusion of
generated sources from every tool, the console summaries, the problems report,
the [findings file](tools.md#the-findings-file), and the profiles. The settings
below are the `STANDARD` ones.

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

`stlFmt` runs `spotlessApply`, and `stlFmtCheck` runs `spotlessCheck`.

## Error Prone and NullAway

```kotlin title="build.gradle.kts"
plugins { id("net.ltgt.errorprone") version "5.2.0" }

dependencies {
    errorprone("com.google.errorprone:error_prone_core:2.54.0")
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

`RequireExplicitNullMarking` is in NullAway's jar, so you can only use it when
NullAway is on the `errorprone` configuration. Set it only on `compileJava`,
because on a test source set it requires a `package-info.java` there. If
`allErrorsAsWarnings` is on, use `CheckSeverity.WARN`, because an explicit
`ERROR` overrides it.

`stlLint` runs the `compile…Java` task of every source set (`compileJava`,
`compileTestJava`, `compileIntegrationTestJava`, and so on). With Spring Boot's
`org.springframework.boot.aot` plugin, it skips `aot` and `aotTest`. Those
contain code that `processAot` generates and Error Prone skips, and a task that
depends on compiling them would also run `processAot` and `processTestAot`.
`stlFmt` excludes them from Spotless's `target` for the same reason.

`LENIENT` also sets NullAway to a warning, because an explicit `ERROR` overrides
`allErrorsAsWarnings`. Every profile passes `-Xmaxwarns 10000 -Xmaxerrs 10000`,
because javac stops printing after 100 of each.

Sterling also keeps Error Prone loaded between compiles, with a [custom javac
plugin](error-prone.md#keeping-error-prone-loaded-between-compiles). Plain
Gradle has no setting for that.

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
// Test classes aren't analyzed, nor Spring Boot AOT's generated ones.
tasks.spotbugsTest { enabled = false }
tasks.matching { it.name.startsWith("spotbugsAot") }.configureEach { enabled = false }
```

Sterling also reuses up to 4 SpotBugs processes across modules, where these
scripts start one for each (see [Performance](performance.md)). Plain Gradle has
no setting for that.

Sterling uses `com.github.spotbugs-base` and registers `spotbugsMain` itself, so
SpotBugs isn't attached to `check`. The full plugin does attach it, which is why
you can't apply the two together. This is Sterling's default exclude filter:

```xml
<FindBugsFilter>
  <!-- Spring constructor injection and records store and return mutable fields. -->
  <Match><Bug pattern="EI_EXPOSE_REP,EI_EXPOSE_REP2"/></Match>
  <!-- Throwing from a constructor only matters for finalizer attacks. -->
  <Match><Bug pattern="CT_CONSTRUCTOR_THROW"/></Match>
</FindBugsFilter>
```

Sterling also adds a `<Match>` for every class compiled from generated sources,
which are source directories under `build/generate*` and the output of
annotation processors. Do the same if you use code generators. Sterling's
`stlGeneratedClasses` task writes the list to
`build/sterling/generated-classes.txt`.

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

`stlCov` runs every `Test` task, including suites such as `integrationTest`,
then the report and the verification. JaCoCo skips the verification when no test
ran, but Sterling runs it, so code without tests fails. Sterling also excludes
the generated classes above and, with the Spring Boot plugin, the application's
main class. It attaches the JaCoCo agent only when coverage is on, and reads the
packages to instrument from the test classpath. The thresholds are 80% and 70%
in `STANDARD`, and 95% and 85% in `STRICT`.

`sterlingTestedBy` adds another module's execution data. In plain Gradle,
publish the `.exec` files in a consumable configuration of the testing module,
and add them to `executionData` in the tested one. Gradle's `jacoco` plugin
publishes one variant per test suite, so a module with two suites is ambiguous.

Plain Gradle has no equivalent of the `newCodeFrom` settings. Error Prone and
SpotBugs check whole source sets, and only SpotBugs has a baseline. JaCoCo's rules
apply
to a project, package, or class, not to the lines a branch changed. The closest
plugin is [Delta Coverage](https://github.com/gw-kit/delta-coverage-plugin),
which reads the same git diff and applies rules to it. It has to be applied to
the root project, and it adds its dependencies to the build's classpath, which
is why Sterling reads git itself.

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

`stlFix` doesn't have a plain Gradle equivalent worth copying. It runs the
compilations with `-XepPatchChecks:...` and `-XepPatchLocation:IN_PLACE`, never
cached, and then `spotlessApply`.
