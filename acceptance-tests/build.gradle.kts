plugins {
    id("fairshare.testing.conventions")
    id("fairshare.quality.formatting-conventions")
    id("fairshare.quality.static-analysis-conventions")
}

group = "fairshare.acceptance"

@Suppress("UnstableApiUsage")
testing {
    suites {
        register<JvmTestSuite>("acceptanceTest") {
            useJUnitJupiter(libs.versions.junit.get())

            targets {
                all {
                    testTask.configure {
                        outputs.upToDateWhen { false }
                        outputs.doNotCacheIf("Tests run against an externally managed application") { true }
                    }
                }
            }
        }
    }
}

configurations {
    named("acceptanceTestImplementation") {
        extendsFrom(testImplementation.get())
    }

    named("acceptanceTestRuntimeOnly") {
        extendsFrom(testRuntimeOnly.get())
    }
}

dependencies {
    add("acceptanceTestImplementation", platform(libs.spring.boot.bom))
    add("acceptanceTestImplementation", "tools.jackson.core:jackson-databind")
    add("acceptanceTestImplementation", "tools.jackson.module:jackson-module-kotlin")
}
