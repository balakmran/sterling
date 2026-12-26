plugins {
    java
    id("dev.balakmran.sterling") version "0.12.0" // x-release-please-version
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

// The project is far below 80% overall, so only the lines a branch changes are measured.
sterling { coverage { newCodeFrom = "main" } }
