package fairshare.bootstrap.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.queries.groups.GetGroup
import fairshare.application.queries.ports.LoadGroupView
import fairshare.infrastructure.metadata.randomEventId
import fairshare.infrastructure.metadata.randomGroupId
import fairshare.infrastructure.metadata.utcClock
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.support.TransactionTemplate

@Configuration(proxyBeanMethods = false)
internal class GroupConfiguration {
    @Bean
    fun createGroup(append: AppendEvents, save: SaveGroupView, transactions: TransactionTemplate): CreateGroup =
        CreateGroup(append, save, transactions, utcClock, randomGroupId, randomEventId)

    @Bean
    fun getGroup(load: LoadGroupView): GetGroup = GetGroup(load)
}
