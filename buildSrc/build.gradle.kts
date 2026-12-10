plugins {
    `kotlin-dsl`
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1"
}

repositories {
    gradlePluginPortal()
    mavenCentral()
}

dependencies {
    implementation(kotlin("gradle-plugin"))
    implementation("org.jlleitschuh.gradle:ktlint-gradle:15.0.1")
}
