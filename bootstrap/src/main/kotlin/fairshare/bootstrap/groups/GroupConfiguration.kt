package fairshare.bootstrap.groups

import fairshare.application.events.commands.AppendEvents
import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.application.groups.queries.GetGroup
import fairshare.application.groups.queries.LoadGroupView
import fairshare.domain.events.EventId
import fairshare.domain.groups.GroupId
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Configuration(proxyBeanMethods = false)
internal class GroupConfiguration {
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
