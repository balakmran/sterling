pluginManagement { repositories { gradlePluginPortal() } }

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        // Spotless, Error Prone and SpotBugs Gradle plugins are published here.
        gradlePluginPortal()
    }
}

rootProject.name = "sterling"

include("sterling-gradle-plugin")

// Simulated-release copies leave agent-plugins/evals out, so the harness is optional.
if (file("agent-plugins/evals/harness").isDirectory) {
    include("eval-harness")
    project(":eval-harness").projectDir = file("agent-plugins/evals/harness")
}
