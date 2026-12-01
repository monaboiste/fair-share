package fairshare.application.groups

import fairshare.application.events.commands.AppendEvents
import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.application.groups.queries.GetGroup
import fairshare.application.groups.queries.LoadGroupView
import fairshare.domain.events.EventId
import fairshare.domain.groups.GroupId
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/** Imports the Group use cases. The importing application supplies the ports, transaction template, and clock. */
@Configuration(proxyBeanMethods = false)
@Import(GroupConfiguration.EstablishGroupConfig::class, GroupConfiguration.GetGroupConfig::class)
public class GroupConfiguration {

    /** Spring wiring for the Group establishment use case. */
    @Configuration(proxyBeanMethods = false)
    public class EstablishGroupConfig {
        /** Builds the use case with the supplied write ports, transaction template, and clock. */
        @Bean
        public fun establishGroup(
            appendEvents: AppendEvents,
            projector: GroupReadModelProjector,
            transactions: TransactionTemplate,
            clock: Clock,
        ): EstablishGroup =
            EstablishGroup(appendEvents, projector, transactions, clock, GroupId::random, EventId::random)
    }

    /** Spring wiring for the Group retrieval use case. */
    @Configuration(proxyBeanMethods = false)
    public class GetGroupConfig {
        /** Builds the use case with the supplied Group view port. */
        @Bean
        public fun getGroup(loadGroupView: LoadGroupView): GetGroup = GetGroup(loadGroupView)
    }
}
