plugins {
    id("fairshare.spring.application-conventions")
    id("fairshare.observability.tracing-conventions")
    id("fairshare.quality.conventions")
}

group = "fairshare.bootstrap"

dependencies {
    implementation(project(":application"))
    implementation(project(":infrastructure"))

    runtimeOnly("org.springframework.boot:spring-boot-starter-webmvc")
    runtimeOnly("org.springframework.boot:spring-boot-starter-validation")

    testImplementation(project(":domain"))
    testImplementation(testFixtures(project(":infrastructure")))
    testImplementation("org.springframework:spring-jdbc")
    testImplementation("org.springframework:spring-test")
    testImplementation("org.springframework:spring-tx")
    testImplementation(libs.joda.money)
}

tasks.bootJar {
    archiveFileName.set("fair-share.jar")
}
