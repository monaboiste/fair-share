package fairshare.config

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.LoadEvents
import fairshare.application.groups.commands.ChangeSettlementCurrency
import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.application.groups.queries.GetGroup
import fairshare.application.groups.queries.LoadGroupView
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/** Imports the Group use cases. The importing application supplies the ports, transaction template, and clock. */
@Configuration(proxyBeanMethods = false)
@Import(
    GroupConfiguration.EstablishGroupConfig::class,
    GroupConfiguration.GetGroupConfig::class,
    GroupConfiguration.ChangeSettlementCurrencyConfig::class,
)
internal class GroupConfiguration {

    /** Spring wiring for the Group establishment use case. */
    @Configuration(proxyBeanMethods = false)
    internal class EstablishGroupConfig {
        /** Builds the use case with the supplied write ports, transaction template, and clock. */
        @Bean
        internal fun establishGroup(
            appendEvents: AppendEvents,
            projector: GroupReadModelProjector,
            transactions: TransactionTemplate,
            clock: Clock,
        ): EstablishGroup = EstablishGroup(appendEvents, projector, transactions, clock)
    }

    @Configuration(proxyBeanMethods = false)
    internal class ChangeSettlementCurrencyConfig {
        @Bean
        internal fun changeSettlementCurrency(
            loadEvents: LoadEvents,
            appendEvents: AppendEvents,
            projector: GroupReadModelProjector,
            transactions: TransactionTemplate,
            clock: Clock,
        ): ChangeSettlementCurrency = ChangeSettlementCurrency(loadEvents, appendEvents, projector, transactions, clock)
    }

    /** Spring wiring for the Group retrieval use case. */
    @Configuration(proxyBeanMethods = false)
    internal class GetGroupConfig {
        /** Builds the use case with the supplied Group view port. */
        @Bean
        internal fun getGroup(loadGroupView: LoadGroupView): GetGroup = GetGroup(loadGroupView)
    }
}
