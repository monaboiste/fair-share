package fairshare.bootstrap.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.GroupReadModelProjector
import fairshare.application.queries.groups.GetGroup
import fairshare.application.queries.ports.LoadGroupView
import fairshare.domain.events.EventId
import fairshare.domain.groups.GroupId
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Configuration(proxyBeanMethods = false)
internal class GroupConfiguration {
    @Bean
    fun createGroup(
        appendEvents: AppendEvents,
        projector: GroupReadModelProjector,
        transactions: TransactionTemplate,
        clock: Clock,
    ): CreateGroup = CreateGroup(appendEvents, projector, transactions, clock, GroupId::random, EventId::random)

    @Bean
    fun getGroup(loadGroupView: LoadGroupView): GetGroup = GetGroup(loadGroupView)
}
