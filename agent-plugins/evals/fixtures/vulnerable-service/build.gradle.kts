plugins {
    java
    id("org.springframework.boot") version "4.1.0"
    id("io.spring.dependency-management") version "1.1.7"
    id("dev.balakmran.sterling") version "0.10.0" // x-release-please-version
}

group = "com.example"

version = "0.0.1-SNAPSHOT"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("com.thoughtworks.xstream:xstream:1.4.17")
    implementation("commons-lang:commons-lang:2.6")
    implementation("org.apache.commons:commons-text:1.9")
    implementation("org.yaml:snakeyaml:1.33")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
