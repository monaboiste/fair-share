package fairshare.infrastructure.rest.config

import fairshare.application.groups.GroupConfiguration
import fairshare.infrastructure.persistence.PersistenceConfiguration
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@TestConfiguration(proxyBeanMethods = false)
@Import(GroupConfiguration::class, PersistenceConfiguration::class)
internal class GroupApplicationTestConfiguration {
    @Bean
    fun clock(): Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
}
