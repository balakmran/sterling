import dev.balakmran.sterling.Profile
import info.solidsoft.gradle.pitest.PitestPluginExtension
import org.gradle.plugin.compatibility.compatibility
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    `java-gradle-plugin`
    // Applied at the end, for a run of pitest only: see there.
    alias(libs.plugins.pitest.gradle) apply false
    alias(libs.plugins.plugin.publish)
    // The last released Sterling gates this build, so a broken change can't block its own fix.
    alias(libs.plugins.sterling)
}

group = "dev.balakmran.sterling"

version = providers.fileContents(layout.settingsDirectory.file("version.txt")).asText.get().trim()

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
    // Puts javadoc in every build; the Plugin Portal also expects the jar.
    withJavadocJar()
}

sterling {
    // Explicit, so -Psterling.profile from a build that includes this one doesn't apply here.
    profile = Profile.STANDARD
    errorProne {
        // Fails on warnings too, as -Werror did before Sterling gated this build.
        warningsAsErrors = true
    }
    // Every package must be @NullMarked, so a new one can't go unchecked.
    nullAway {
        requireExplicitNullMarking = true
        jspecifyMode = true
    }
    // TestKit runs the plugin in other daemons, so JaCoCo can't see what functionalTest covers.
    coverage {
        enabled = false
        testTasks = setOf("test")
    }
}

tasks.withType<JavaCompile>().configureEach {
    // JVM 17 bytecode loads on a JDK 17 daemon, so Sterling can fail with a clear message.
    options.release = 17
    options.compilerArgs.add("-Xlint:all")
}

tasks.javadoc {
    // Missing or broken docs on the public API fail the build.
    (options as StandardJavadocDocletOptions).apply {
        addBooleanOption("Xdoclint:all", true)
        addBooleanOption("Xwerror", true)
    }
}

dependencies {
    implementation(libs.errorprone.gradle)
    implementation(libs.jgit)
    implementation(libs.spotbugs.gradle)
    implementation(libs.spotless.gradle)
    implementation(libs.spotless.lib)
}

// The tool versions Sterling pins, read by the plugin at runtime (ToolVersions.java).
val generatedResources = layout.buildDirectory.dir("generated/sterling-resources")
val versionResource =
    tasks.register<WriteProperties>("generateVersionResource") {
        description = "Writes Sterling's pinned tool versions into a plugin resource."
        destinationFile = generatedResources.map {
            it.file("dev/balakmran/sterling/versions.properties")
        }
        property("sterling", version)
        property("google-java-format", libs.versions.google.java.format)
        property("spotless", libs.versions.spotless.asProvider())
        property("errorprone", libs.versions.errorprone.asProvider())
        property("nullaway", libs.versions.nullaway)
        property("jspecify", libs.versions.jspecify)
        property("spotbugs", libs.versions.spotbugs.asProvider())
        property("jacoco", libs.versions.jacoco)
    }

sourceSets.main { resources.srcDir(files(generatedResources).builtBy(versionResource)) }

// Lists the pinned tools' own rules, for the plugin to pack. The tools stay off every other
// class path: only this program, which never ships, uses them.
val ruleTables = sourceSets.create("ruleTables")

dependencies {
    ruleTables.implementationConfigurationName(libs.errorprone.core)
    ruleTables.runtimeOnlyConfigurationName(libs.spotbugs)
}

// Error Prone's classes are for Java 21.
tasks.named<JavaCompile>(ruleTables.compileJavaTaskName) { options.release = 21 }

val ruleTablesDir = layout.buildDirectory.dir("generated/sterling-rule-tables")
val ruleTablesResource =
    tasks.register<JavaExec>("generateRuleTables") {
        description = "Writes the pinned Error Prone's checks and SpotBugs' patterns as resources."
        classpath = ruleTables.runtimeClasspath
        mainClass = "dev.balakmran.sterling.tables.RuleTables"
        val directory = ruleTablesDir
        outputs.dir(directory).withPropertyName("tables")
        outputs.cacheIf { true }
        argumentProviders.add(
            CommandLineArgumentProvider {
                listOf(directory.get().dir("dev/balakmran/sterling").asFile.path)
            }
        )
    }

sourceSets.main { resources.srcDir(files(ruleTablesDir).builtBy(ruleTablesResource)) }

// A javac plugin that runs in Gradle's compiler process, so it's a jar of its own in Sterling's.
val errorProneLoader = sourceSets.create("errorProneLoader")
val errorProneLoaderJar =
    tasks.register<Jar>("errorProneLoaderJar") {
        description = "Packs the javac plugin that keeps Error Prone loaded."
        from(errorProneLoader.output)
        archiveFileName = "errorprone-loader.jar"
        destinationDirectory = layout.buildDirectory.dir("errorprone-loader")
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

tasks.processResources { from(errorProneLoaderJar) { into("dev/balakmran/sterling") } }

// The Plugin Portal description, and the tagline the README, CLAUDE.md and package-info repeat.
val pluginDescription =
    "One code-quality gate for Java 21+ Gradle builds: google-java-format, " +
        "Error Prone, NullAway with JSpecify, SpotBugs and JaCoCo, at versions " +
        "tested together, run by stlCheck and tuned by one profile."

// Put TestKit's Gradle home under Gradle User Home so CI's setup-gradle cache covers it.
val testKitDir = gradle.gradleUserHomeDir.resolve("testkit").absolutePath

testing {
    suites {
        // Helpers that the unit and functional tests share.
        withType<JvmTestSuite>()
            .matching { it.name != "fuzzTest" }
            .configureEach { sources { java.srcDir("src/sharedTest/java") } }

        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.versions.junit)
            dependencies {
                // The Gradle API is compile-only; ProjectBuilder needs it at runtime.
                implementation(gradleApi())
                // Checks the plugin authoring rules on the compiled classes, run by Jupiter.
                implementation(libs.archunit)
                implementation(libs.assertj)
                // Property-based and stateful tests, on its own engine beside Jupiter.
                implementation(libs.jqwik)
                implementation(libs.json.schema.validator)
                implementation(libs.junit.jupiter.api)
                // The oracle for the version order of fix-cves' Scan.java.
                implementation(libs.maven.artifact)
            }
            // The pin, docs and tagline tests compare the code with these files.
            targets.configureEach {
                testTask.configure {
                    val catalog = layout.settingsDirectory.file("gradle/libs.versions.toml")
                    val versionFile = layout.settingsDirectory.file("version.txt")
                    val readme = layout.settingsDirectory.file("README.md")
                    val claude = layout.settingsDirectory.file("CLAUDE.md")
                    val packageInfo =
                        layout.projectDirectory.file(
                            "src/main/java/dev/balakmran/sterling/package-info.java"
                        )
                    val guide = layout.settingsDirectory.dir("docs")
                    val zensical = layout.settingsDirectory.file("zensical.toml")
                    val agentPlugins = layout.settingsDirectory.dir("agent-plugins")
                    // Not agent-plugins/evals, whose harness has build outputs of its own.
                    val agentPluginInputs =
                        listOf(agentPlugins.dir("sterling"), agentPlugins.dir("schemas"))
                    inputs
                        .files(catalog, versionFile, readme, claude, packageInfo, zensical)
                        .withPathSensitivity(PathSensitivity.RELATIVE)
                    // Every page, so a new folder reruns the tests; plans and reviews aren't
                    // published, so editing one doesn't.
                    inputs
                        .files(
                            guide.asFileTree.matching {
                                include(
                                    "**/*.md",
                                    "**/*.json",
                                    "**/*.txt",
                                    "**/*.html",
                                    "**/*.js",
                                )
                                exclude("plans/**", "reviews/**")
                            }
                        )
                        .withPathSensitivity(PathSensitivity.RELATIVE)
                    inputs.files(agentPluginInputs).withPathSensitivity(PathSensitivity.RELATIVE)
                    inputs
                        .file(layout.settingsDirectory.file("release-please-config.json"))
                        .withPathSensitivity(PathSensitivity.RELATIVE)
                    inputs.property("pluginDescription", pluginDescription)
                    systemProperty("sterling.catalog", catalog.asFile.absolutePath)
                    systemProperty("sterling.versionFile", versionFile.asFile.absolutePath)
                    systemProperty("sterling.readme", readme.asFile.absolutePath)
                    systemProperty("sterling.guide", guide.asFile.absolutePath)
                    systemProperty("sterling.schemas", guide.dir("schemas").asFile.absolutePath)
                    systemProperty("sterling.zensical", zensical.asFile.absolutePath)
                    systemProperty("sterling.agentPlugins", agentPlugins.asFile.absolutePath)
                    systemProperty("sterling.claude", claude.asFile.absolutePath)
                    systemProperty("sterling.packageInfo", packageInfo.asFile.absolutePath)
                    systemProperty("sterling.description", pluginDescription)
                    // The authoring rules check the Error Prone loader's classes too.
                    val loaderClasses = errorProneLoader.output.classesDirs
                    inputs.files(loaderClasses).withPathSensitivity(PathSensitivity.RELATIVE)
                    jvmArgumentProviders.add(
                        CommandLineArgumentProvider {
                            listOf("-Dsterling.errorProneLoaderClasses=${loaderClasses.asPath}")
                        }
                    )
                }
            }
        }

        // Its own suite, since Jazzer instruments its JVM's classes. `check` replays the committed
        // inputs; -Psterling.fuzz=5m looks for new ones for that long.
        register<JvmTestSuite>("fuzzTest") {
            useJUnitJupiter(libs.versions.junit)
            dependencies {
                implementation(project())
                implementation(gradleApi())
                implementation(libs.assertj)
                implementation(libs.jazzer.junit)
                implementation(libs.jgit)
                implementation(libs.junit.jupiter.api)
            }
            targets.configureEach {
                testTask.configure {
                    shouldRunAfter(tasks.test)
                    // Jazzer attaches its agent to the running JVM.
                    jvmArgs("-XX:+EnableDynamicAgentLoading")
                    val duration = providers.gradleProperty("sterling.fuzz").orNull
                    if (!duration.isNullOrBlank()) {
                        val findings = layout.buildDirectory.dir("fuzz").get().asFile
                        systemProperty("JAZZER_FUZZ", "1")
                        systemProperty("jazzer.max_duration", duration)
                        // Where Jazzer leaves its corpus and any input that fails.
                        workingDir = findings
                        doFirst { findings.mkdirs() }
                        outputs.upToDateWhen { false }
                        testLogging.showStandardStreams = true
                    }
                }
            }
        }

        register<JvmTestSuite>("functionalTest") {
            useJUnitJupiter(libs.versions.junit)
            dependencies {
                implementation(gradleTestKit())
                implementation(libs.assertj)
                implementation(libs.jgit)
                implementation(libs.json.schema.validator)
                implementation(libs.junit.jupiter.api)
            }
            targets.configureEach {
                testTask.configure {
                    // One cell, such as -Psterling.test.gradle=9.0.0 -Psterling.test.java=25. A
                    // pull
                    // request's CI runs all four. A blank Gradle version means the wrapper's.
                    functionalTestCell(
                        providers.gradleProperty("sterling.test.gradle").getOrElse(""),
                        providers.gradleProperty("sterling.test.java").getOrElse("21"),
                    )
                    val tag = providers.gradleProperty("sterling.test.tag").orNull
                    if (!tag.isNullOrBlank()) {
                        useJUnitPlatform { includeTags(tag) }
                    }
                    val shard = providers.gradleProperty("sterling.test.shard").orNull
                    if (!shard.isNullOrBlank()) {
                        applyShard(shard, sourceSets["functionalTest"].java.srcDirs)
                    }
                }
            }
        }
    }
}

// Sets up a functional-test task for one cell: the Gradle version ("" for the wrapper's) and the
// consumer toolchain.
fun Test.functionalTestCell(gradle: String, java: String) {
    shouldRunAfter(tasks.test)
    val parallelism =
        providers
            .gradleProperty("sterling.test.parallelism")
            .map {
                requireNotNull(it.toIntOrNull()) {
                    "sterling.test.parallelism must be an integer (was $it)."
                }
            }
            .getOrElse((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
    require(parallelism >= 1) { "sterling.test.parallelism must be >= 1 (was $parallelism)." }
    // One fork with parallel JUnit execution keeps TestKit daemons bounded and splits large
    // classes; maxParallelForks only splits by class.
    maxParallelForks = 1
    if (parallelism > 1) {
        systemProperty("junit.jupiter.execution.parallel.enabled", "true")
        systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
        systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
        systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
        systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", parallelism)
        systemProperty("junit.jupiter.execution.parallel.config.fixed.max-pool-size", parallelism)
    }
    // CI logs show the assertion, not just the exception type.
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    systemProperty("sterling.gradleVersion", gradle)
    systemProperty("sterling.javaVersion", java)
    // The agent plugin's scripts, and this build's wrapper for the projects they run against.
    val agentPlugins = layout.settingsDirectory.dir("agent-plugins")
    // Not agent-plugins/evals, whose harness has build outputs of its own.
    inputs
        .files(agentPlugins.dir("sterling"), agentPlugins.dir("schemas"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .files(
            layout.settingsDirectory.file("gradlew"),
            layout.settingsDirectory.dir("gradle/wrapper"),
        )
        .withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("sterling.agentPlugins", agentPlugins.asFile.absolutePath)
    systemProperty("sterling.wrapper", layout.settingsDirectory.asFile.absolutePath)
    // The JSON Schemas that real output from stlInfo, the findings file and the scripts must meet.
    val schemas = layout.settingsDirectory.dir("docs/schemas")
    inputs.dir(schemas).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("sterling.schemas", schemas.asFile.absolutePath)
    // The init script the docs site serves for trying Sterling on a build.
    val trialScript = layout.settingsDirectory.file("docs/sterling-trial.init.gradle")
    inputs.file(trialScript).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("sterling.trialScript", trialScript.asFile.absolutePath)
    // JDK 17 checks the below-21 failures; 21 and 25 are consumer toolchains, plus the cell's own.
    val jdks = (listOf(17, 21, 25) + java.toInt()).distinct().associateWith { jdkPath(it) }
    // A local, so the lambda doesn't capture the script for the configuration cache.
    val testKitDirPath = testKitDir
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            jdks.map { (version, path) -> "-Dsterling.jdk$version=${path.get()}" } +
                "-Dsterling.testKitDir=$testKitDirPath"
        }
    )
    // Lets tests assert pinned versions without repeating them.
    systemProperty(
        "sterling.spotbugsVersion",
        libs.versions.spotbugs.asProvider().get(),
    )
    systemProperty(
        "sterling.errorproneVersion",
        libs.versions.errorprone.asProvider().get(),
    )
    systemProperty("sterling.nullawayVersion", libs.versions.nullaway.get())
    systemProperty("sterling.jspecifyVersion", libs.versions.jspecify.get())
    systemProperty("sterling.jacocoVersion", libs.versions.jacoco.get())
    systemProperty(
        "sterling.googleJavaFormatVersion",
        libs.versions.google.java.format.get(),
    )
}

// Classes whose tests take several times longer than the rest, and by how much.
val slowTests = mapOf("CveScanTest" to 5, "AgentScriptsTest" to 2)

// Splits *Test.java across shards, balancing by test-annotation count and slowTests.
fun Test.applyShard(shardSpec: String, srcDirs: Set<File>) {
    val parts = shardSpec.split("/")
    require(parts.size == 2) {
        "sterling.test.shard must be <index>/<total> (was $shardSpec)."
    }
    val index =
        requireNotNull(parts[0].toIntOrNull()) {
            "sterling.test.shard index must be an integer (was ${parts[0]})."
        }
    val total =
        requireNotNull(parts[1].toIntOrNull()) {
            "sterling.test.shard total must be an integer (was ${parts[1]})."
        }
    require(total >= 1 && index in 1..total) {
        "sterling.test.shard must have 1 <= index <= total (was $shardSpec)."
    }
    val testAnnotation = Regex("@(?:Test|ParameterizedTest|RepeatedTest|TestFactory)\\b")
    val weighted =
        srcDirs
            .filter { it.isDirectory }
            .flatMap { root ->
                root
                    .walkTopDown()
                    .filter { it.isFile && it.name.endsWith("Test.java") }
                    .map { file ->
                        val className =
                            root
                                .toPath()
                                .relativize(file.toPath())
                                .toString()
                                .replace(File.separatorChar, '.')
                                .removeSuffix(".java")
                        val count = testAnnotation.findAll(file.readText()).count().coerceAtLeast(1)
                        count * (slowTests[file.nameWithoutExtension] ?: 1) to className
                    }
                    .toList()
            }
            .sortedWith(compareByDescending<Pair<Int, String>> { it.first }.thenBy { it.second })

    val buckets = Array(total) { mutableListOf<String>() }
    val weights = IntArray(total)
    for ((weight, className) in weighted) {
        val lightest = weights.indices.minBy { weights[it] }
        buckets[lightest].add(className)
        weights[lightest] += weight
    }
    val chosen = buckets[index - 1]
    require(chosen.isNotEmpty()) {
        "sterling.test.shard $shardSpec has no test classes (total classes: ${weighted.size})."
    }
    filter { chosen.forEach { includeTestsMatching(it) } }
}

fun jdkPath(version: Int): Provider<String> =
    javaToolchains
        .launcherFor { languageVersion = JavaLanguageVersion.of(version) }
        .map { it.metadata.installationPath.asFile.absolutePath }

gradlePlugin {
    testSourceSets(sourceSets["functionalTest"])
    website = "https://balakmran.github.io/sterling/"
    vcsUrl = "https://github.com/balakmran/sterling"
    // Search terms first, then the tools by name.
    val portalTags =
        listOf(
            "java",
            "code-quality",
            "static-analysis",
            "spring-boot",
            "google-java-format",
            "error-prone",
            "nullaway",
            "jspecify",
            "spotbugs",
            "jacoco",
        )
    plugins {
        register("sterling") {
            id = "dev.balakmran.sterling"
            implementationClass = "dev.balakmran.sterling.SterlingPlugin"
            displayName = "Sterling"
            // From plugin-publish. Functional tests run with --configuration-cache-problems=fail,
            // and a multi-module test runs the gate with --isolated-projects on Gradle 9.7+.
            compatibility {
                features {
                    configurationCache = true
                    isolatedProjects = true
                }
            }
            description = pluginDescription
            tags = portalTags
        }
    }
}

tasks.validatePlugins {
    enableStricterValidation = true
    failOnWarning = true
}

// The pure core: logic that unit tests call, as opposed to the task glue and wiring that only
// TestKit builds run. Unit coverage and mutation testing both measure it. Glob patterns on class
// names under dev.balakmran.sterling, as PIT writes them.
val pureCore =
    listOf(
        "internal.*",
        "CoverageExclusion*",
        "CoverageScope*",
        "Flags*",
        "Profile*",
        "SpringAot*",
        "ToolVersions*",
        "Validation*",
        "VersionOverrides*",
    )
val taskGlue =
    listOf(
        "internal.CoverageDataTask*",
        "internal.CoverageNewCodeTask*",
        "internal.CoverageTestsTask*",
        "internal.ErrorProneLoaderTask*",
        "internal.FindingsTask*",
        "internal.LintNewCodeTask*",
        "internal.NoWarn*",
        "internal.OpenProcessing*",
        "internal.PatchChecks*",
        "internal.ProblemReports*",
        "internal.ProblemsReporter*",
        "internal.SpotbugsNewCodeTask*",
        "internal.SpotbugsReport*",
        "internal.ToolchainCheckTask*",
        "internal.WarmSpotbugs*",
    )

// PIT's class globs as Ant patterns for JaCoCo; a trailing ".*" takes subpackages, as PIT's does.
fun jacocoPattern(glob: String): String {
    val path = "dev/balakmran/sterling/" + glob.replace('.', '/')
    return if (path.endsWith("/*")) path + "*" else path
}

// Unit-test coverage of the pure core. Sterling's own gate leaves coverage off, since TestKit runs
// the plugin in other processes the agent can't see.
val unitCoveredClasses =
    sourceSets.main.get().output.classesDirs.asFileTree.matching {
        include(pureCore.map { jacocoPattern(it) })
        exclude(taskGlue.map { jacocoPattern(it) })
    }
val unitCoverageData =
    tasks.test.map { it.extensions.getByType<JacocoTaskExtension>().destinationFile!! }

tasks.register<JacocoReport>("unitCoverageReport") {
    group = "verification"
    description = "Reports the unit tests' coverage of the plugin's pure core."
    dependsOn(tasks.test)
    executionData.setFrom(unitCoverageData)
    classDirectories.setFrom(unitCoveredClasses)
    sourceDirectories.setFrom(sourceSets.main.get().allJava.srcDirs)
    reports {
        xml.required = true
        html.required = true
    }
}

tasks.register<JacocoCoverageVerification>("unitCoverageVerification") {
    group = "verification"
    description = "Fails when the unit tests cover less of the plugin's pure core than they do now."
    dependsOn(tasks.test)
    executionData.setFrom(unitCoverageData)
    classDirectories.setFrom(unitCoveredClasses)
    violationRules {
        rule {
            limit {
                counter = "INSTRUCTION"
                value = "COVEREDRATIO"
                minimum = "0.95".toBigDecimal()
            }
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = "0.91".toBigDecimal()
            }
        }
    }
    // The report is what shows which class fell short.
    finalizedBy("unitCoverageReport")
}

// A few seconds on top of the tests: the agent costs under a second, and the report the rest.
tasks.check { dependsOn("unitCoverageVerification", "fuzzTest") }

// Sterling's listener, registered first, switches the agent off while coverage is off. This one
// runs after it, so every run of `test` is measured and the task keeps one cache key.
val unitTestPath = "${project.path}:test"

gradle.taskGraph.whenReady {
    if (hasTask(unitTestPath)) {
        tasks.test { extensions.getByType<JacocoTaskExtension>().isEnabled = true }
    }
}

// Mutation testing of the pure core is slow, so a run that names the task applies the plugin, and
// no other does: it calls Configuration.setVisible, which Gradle deprecates, and CI fails on that.
// Run `./gradlew :sterling-gradle-plugin:pitest`.
if (gradle.startParameter.taskNames.any { it == "pitest" || it.endsWith(":pitest") }) {
    apply(plugin = libs.plugins.pitest.gradle.get().pluginId)
    configure<PitestPluginExtension> {
        pitestVersion = libs.versions.pitest.asProvider()
        junit5PluginVersion = libs.versions.pitest.junit5
        targetClasses = pureCore.map { "dev.balakmran.sterling.$it" }.toSet()
        excludedClasses = taskGlue.map { "dev.balakmran.sterling.$it" }.toSet()
        targetTests = setOf("dev.balakmran.sterling.*")
        // Property tests crash or time out in PIT's minions; the others read the repository or run
        // other programs, which a minion doesn't have the properties for.
        excludedTestClasses =
            setOf(
                "*PropertyTest",
                "*.AgentPluginTest",
                "*.AuthoringRulesTest",
                "*.DocsTest",
                "*.ProblemMatcherTest",
                "*.SchemasTest",
                "*.TaglineTest",
                "*.ToolVersionsTest",
                "*.VersionCatalogTest",
            )
        jvmPath =
            javaToolchains
                .launcherFor { languageVersion = JavaLanguageVersion.of(21) }
                .map { it.executablePath }
        // What Gradle gives its test workers, which ProjectBuilder needs, and the guide's schemas.
        jvmArgs =
            listOf(
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.prefs/java.util.prefs=ALL-UNNAMED",
                "--add-opens=java.base/java.nio.charset=ALL-UNNAMED",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED",
                "--add-opens=java.base/java.util.concurrent.atomic=ALL-UNNAMED",
                "--add-opens=java.xml/javax.xml.namespace=ALL-UNNAMED",
                "--add-opens=java.base/java.time=ALL-UNNAMED",
                "-Dsterling.guide=${layout.settingsDirectory.dir("docs").asFile.absolutePath}",
                "-Dsterling.schemas=${layout.settingsDirectory.dir("docs/schemas").asFile.absolutePath}",
            )
        // Two minions at most: each is a JVM beside the Gradle daemon.
        threads = 2
        // The score measured when last raised, rounded down; the aim was 85.
        mutationThreshold = 91
        outputFormats = setOf("HTML", "XML")
        timestampedReports = false
    }
}
