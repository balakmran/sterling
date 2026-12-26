plugins {
    java
    id("dev.balakmran.sterling") version "0.12.0" // x-release-please-version
}

group = "com.example"

version = "0.0.1-SNAPSHOT"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories {
    // @sterling-eval-maven-repo
    mavenCentral { content { excludeGroup("example.eval") } }
}

dependencies {
    implementation("example.eval:quarantine-lib:1.0.0")
    implementation("example.eval:blocked-lib:1.0.0")
    testImplementation(platform("org.junit:junit-bom:6.0.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
