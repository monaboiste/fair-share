import fairshare.buildlogic.implementation

plugins {
    id("fairshare.persistence.sqlite-migration-conventions")
    id("fairshare.persistence.protobuf-conventions")
    id("fairshare.observability.logging-conventions")
    id("fairshare.spring.library-conventions")
    id("fairshare.quality.conventions")
    id("fairshare.testing.fixture-conventions")
}

group = "fairshare.infrastructure"

dependencies {
    implementation(project(":application"))
    implementation(project(":domain"))

    implementation("org.springframework.boot:spring-boot")
    implementation("org.springframework:spring-beans")
    implementation("org.springframework:spring-core")
    implementation("org.springframework:spring-jdbc")
    implementation("org.springframework:spring-tx")

    implementation("org.springframework:spring-web")
    implementation("org.springframework:spring-webmvc")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation("com.fasterxml.jackson.core:jackson-annotations")
    implementation("tools.jackson.core:jackson-core")
    implementation("tools.jackson.core:jackson-databind")

    implementation("org.xerial:sqlite-jdbc")
    implementation(libs.protobuf.java)
    implementation(libs.joda.money)
    compileOnly("org.jspecify:jspecify")

    implementation("jakarta.validation:jakarta.validation-api")

    runtimeOnly("tools.jackson.module:jackson-module-kotlin")

    testImplementation("org.springframework:spring-test")
    testImplementation("org.springframework.boot:spring-boot-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.hamcrest:hamcrest")
    testImplementation("org.mockito:mockito-core")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core")
    testImplementation("tools.jackson.module:jackson-module-kotlin")
    testImplementation(libs.liquibase.core)

    testFixturesImplementation("org.xerial:sqlite-jdbc")
    testFixturesImplementation(libs.liquibase.core)

    testRuntimeOnly("org.springframework.boot:spring-boot-starter-validation")
}
