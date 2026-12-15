plugins {
    java
    id("dev.balakmran.sterling") version "0.10.0" // x-release-please-version
}

repositories { mavenCentral() }

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

dependencies {
    // The legacy nullness annotations and Bean Validation, as a Spring service has them.
    implementation("org.springframework:spring-core:7.0.10")
    implementation("jakarta.validation:jakarta.validation-api:3.1.1")
    implementation("com.google.code.findbugs:jsr305:3.0.2")

    testImplementation(platform("org.junit:junit-bom:6.0.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core:3.27.6")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
