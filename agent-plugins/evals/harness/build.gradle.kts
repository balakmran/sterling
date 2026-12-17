import dev.balakmran.sterling.Profile

plugins {
    application
    // The last released Sterling gates this build, as it does the plugin's.
    alias(libs.plugins.sterling)
}

java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

application {
    mainClass = "dev.balakmran.sterling.evals.Evals"
    applicationName = "evals"
}

sterling {
    // Explicit, so -Psterling.profile from a build that includes this one doesn't apply here.
    profile = Profile.STANDARD
    errorProne { warningsAsErrors = true }
    // Every package must be @NullMarked, so a new one can't go unchecked.
    nullAway {
        requireExplicitNullMarking = true
        jspecifyMode = true
    }
    // Tier 0 is a handful of fast checks; a threshold would only invite tests written for it.
    coverage { enabled = false }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.compilerArgs.add("-Xlint:all")
}

tasks.javadoc {
    // Missing or broken docs fail the build, as they do for the plugin.
    (options as StandardJavadocDocletOptions).apply {
        addBooleanOption("Xdoclint:all", true)
        addBooleanOption("Xwerror", true)
    }
}

dependencies {
    implementation(libs.jgit)
    // Brings Jackson, which reads and writes the harness's JSON.
    implementation(libs.json.schema.validator)
}

// Relative paths, read from the repository's root: the working directory of `run`, too.
tasks.named<JavaExec>("run") {
    workingDir = layout.settingsDirectory.asFile
    standardInput = System.`in`
}

testing {
    suites {
        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.versions.junit)
            dependencies {
                implementation(libs.assertj)
                implementation(libs.junit.jupiter.api)
            }
            targets.configureEach {
                testTask.configure {
                    // Tier 0 reads the repository's schemas, fixtures and agent plugin, never a
                    // build.
                    val root = layout.settingsDirectory
                    inputs
                        .files(
                            root.dir("docs/schemas"),
                            root.dir("agent-plugins/evals/fixtures"),
                            root.dir("agent-plugins/sterling"),
                            root.file("version.txt"),
                        )
                        .withPathSensitivity(PathSensitivity.RELATIVE)
                    systemProperty("sterling.evals.repo", root.asFile.absolutePath)
                }
            }
        }
    }
}
