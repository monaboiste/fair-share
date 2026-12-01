import com.google.protobuf.gradle.GenerateProtoTask

plugins {
    id("fairshare.spring.application-conventions")
    id("fairshare.observability.logging-conventions")
    id("fairshare.observability.tracing-conventions")
    id("fairshare.persistence.sqlite-migration-conventions")
    id("fairshare.persistence.protobuf-conventions")
    id("fairshare.quality.conventions")
    id("fairshare.testing.fixture-conventions")
}

group = "fairshare.application"

// TODO
kotlin {
    explicitApi()
}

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
    testFixturesImplementation("org.xerial:sqlite-jdbc")
    testFixturesImplementation(libs.liquibase.core)
}

tasks.bootJar {
    archiveFileName.set("fair-share.jar")
}

// TODO
tasks.withType<GenerateProtoTask>().configureEach {
    notCompatibleWithConfigurationCache("Spring Boot 4.1.1 captures the project in its Protobuf gRPC configuration")
}
