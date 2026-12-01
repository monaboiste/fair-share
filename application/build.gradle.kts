plugins {
    id("fairshare.kotlin.jvm-library-conventions")
    id("fairshare.quality.conventions")
    id("fairshare.testing.fixture-conventions")
    kotlin("plugin.spring")
}

group = "fairshare.application"

dependencies {
    api(project(":domain"))
    api(platform(libs.spring.boot.bom))
    api("org.springframework:spring-tx")
    implementation("org.springframework:spring-context")

    testFixturesApi(project(":domain"))
    testFixturesApi("org.springframework:spring-tx")
    testImplementation(kotlin("test"))
}
