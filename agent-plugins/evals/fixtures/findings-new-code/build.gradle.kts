plugins {
    java
    id("dev.balakmran.sterling") version "0.13.0" // x-release-please-version
}

repositories { mavenCentral() }

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

dependencies {
    testImplementation(platform("org.junit:junit-bom:6.0.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

// Old code has findings and is far below 80%, so only what a branch changes is gated.
sterling {
    errorProne { newCodeFrom = "main" }
    spotbugs { newCodeFrom = "main" }
    coverage { newCodeFrom = "main" }
}
