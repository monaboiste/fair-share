plugins {
    id("fairshare.kotlin.jvm-library-conventions")
    id("fairshare.quality.conventions")
}

group = "fairshare.application"

dependencies {
    api(project(":domain"))
    api(libs.joda.money)
    api(platform(libs.spring.boot.bom))
    api("org.springframework:spring-tx")
}
