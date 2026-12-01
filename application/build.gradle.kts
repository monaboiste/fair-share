plugins {
    id("fairshare.spring.application-conventions")
    id("fairshare.observability.logging-conventions")
    id("fairshare.observability.tracing-conventions")
    id("fairshare.persistence.sqlite-migration-conventions")
    id("fairshare.persistence.protobuf-conventions")
    id("fairshare.testing.fixture-conventions")
    id("fairshare.quality.conventions")
}

group = "fairshare.application"

dependencies {
    implementation(project(":domain"))

    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework:spring-jdbc")
    implementation("org.springframework:spring-tx")
    implementation("org.xerial:sqlite-jdbc")
    implementation(libs.protobuf.java)
    implementation(libs.joda.money)

    runtimeOnly("tools.jackson.module:jackson-module-kotlin")

    testImplementation(libs.liquibase.core)
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("tools.jackson.module:jackson-module-kotlin")
    testImplementation("org.hamcrest:hamcrest")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core")

    testFixturesApi(project(":domain"))
    testFixturesApi(platform(libs.spring.boot.bom))
    testFixturesApi("org.springframework:spring-tx")
    testFixturesImplementation(libs.liquibase.core)
    testFixturesImplementation("org.springframework:spring-jdbc")
    testFixturesImplementation("org.xerial:sqlite-jdbc")
    testFixturesImplementation("tools.jackson.core:jackson-databind")
    testFixturesImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core")
}

tasks.bootJar {
    archiveFileName.set("fair-share.jar")
}
