package fairshare.persistence

import com.autonomousapps.DependencyAnalysisSubExtension
import com.google.protobuf.gradle.GenerateProtoTask
import fairshare.buildlogic.libs
import fairshare.buildlogic.version
import info.solidsoft.gradle.pitest.PitestPluginExtension
import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension

plugins {
    id("com.google.protobuf")
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${libs.version("protoc")}"
    }
}

// Generated Java sources are already outside the Kotlin formatting and Detekt targets.
val generatedPackage = "fairshare.infrastructure.persistence.groups.protobuf.generated"
val generatedMessages = "$generatedPackage.*"
plugins.withId("fairshare.quality.conventions") {
    extensions.configure<KoverProjectExtension> {
        reports.filters.excludes.classes(generatedMessages)
    }
    extensions.configure<PitestPluginExtension> {
        excludedClasses.add(generatedMessages)
    }
    extensions.configure<DependencyAnalysisSubExtension> {
        abi {
            exclusions {
                // The generated Java class signatures are not part of the infrastructure API.
                excludeClasses("${Regex.escape(generatedPackage)}\\..+")
            }
        }
    }
}

/* TODO: workaround for <https://github.com/spring-projects/spring-boot/issues/51459> */
pluginManager.withPlugin("org.springframework.boot") {
    tasks.withType<GenerateProtoTask>().configureEach {
        notCompatibleWithConfigurationCache(
            "Configuration cache incompatibility when combining Spring Boot and Protobuf plugins",
        )
    }
}
