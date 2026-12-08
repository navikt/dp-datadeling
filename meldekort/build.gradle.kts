plugins {
    id("common")
}

dependencies {
    implementation(project(path = ":openapi"))
    implementation(project(path = ":dato"))
    implementation(project(path = ":ktor-client"))
    implementation(libs.kotlin.logging)
    testImplementation(libs.ktor.server.test.host)
}
