plugins {
    alias(libs.plugins.spotless)
}

// Build scripts with ktfmt; Sterling formats its own Java.
spotless {
    kotlinGradle {
        target(
            "*.gradle.kts",
            "sterling-gradle-plugin/*.gradle.kts",
            "agent-plugins/evals/harness/*.gradle.kts",
        )
        ktfmt(libs.versions.ktfmt.get()).kotlinlangStyle()
    }
}
