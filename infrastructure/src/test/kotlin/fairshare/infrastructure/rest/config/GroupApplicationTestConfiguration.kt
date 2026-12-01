package fairshare.infrastructure.rest.config

import fairshare.application.events.commands.AppendEvents
import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.application.groups.queries.GetGroup
import fairshare.application.groups.queries.LoadGroupView
import fairshare.domain.events.EventId
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.persistence.PersistenceConfiguration
import fairshare.infrastructure.persistence.PersistenceTestDatabase
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistrar
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@TestConfiguration(proxyBeanMethods = false)
@Import(PersistenceConfiguration::class)
internal class GroupApplicationTestConfiguration {
    @Bean(destroyMethod = "close")
    fun persistenceTestDatabase(): PersistenceTestDatabase = PersistenceTestDatabase()

    @Bean
    fun persistenceProperties(database: PersistenceTestDatabase): DynamicPropertyRegistrar =
        DynamicPropertyRegistrar { registry ->
            database.properties.forEach { (name, value) ->
                registry.add(name) { value }
            }
        }

    @Bean
    fun clock(): Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)

    @Bean
    fun establishGroup(
        appendEvents: AppendEvents,
        projector: GroupReadModelProjector,
        transactions: TransactionTemplate,
        clock: Clock,
    ): EstablishGroup = EstablishGroup(appendEvents, projector, transactions, clock, GroupId::random, EventId::random)

    @Bean
    fun getGroup(loadGroupView: LoadGroupView): GetGroup = GetGroup(loadGroupView)
}
