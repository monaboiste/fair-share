package fairshare.infrastructure.rest.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.AppendResult
import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.groups.GroupResult
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.events.EventId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.config.RestControllersConfiguration
import fairshare.infrastructure.rest.config.RestJsonConfiguration
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import(RestControllersConfiguration::class, RestJsonConfiguration::class)
internal class GroupMvcTestConfiguration {
    @Bean
    fun groupMvcFixture(): GroupMvcFixture = GroupMvcFixture()

    @Bean
    fun createGroup(fixture: GroupMvcFixture): CreateGroup = fixture.createGroup

    @Bean
    fun getGroup(fixture: GroupMvcFixture): GetGroup = fixture.getGroup
}

internal const val GROUP_ID = "12345678-9abc-def0-1234-56789abcdef0"

internal class GroupMvcFixture {
    var saved: GroupResult? = null
    var appendAttempts: Int = 0
        private set
    var reads: Int = 0
        private set
    var commitFailure: TransactionSystemException? = null
    var readFailure: RuntimeException? = null

    private val transactions = object : AbstractPlatformTransactionManager() {
        override fun doGetTransaction(): Any = Any()

        override fun doBegin(transaction: Any, definition: TransactionDefinition) = Unit

        override fun doCommit(status: DefaultTransactionStatus) {
            commitFailure?.let { throw it }
        }

        override fun doRollback(status: DefaultTransactionStatus) = Unit
    }

    val createGroup = CreateGroup(
        AppendEvents { _, _, _ ->
            appendAttempts++
            AppendResult.Appended(StreamRevision(1))
        },
        SaveGroupView { saved = it },
        TransactionTemplate(transactions),
        Clock.fixed(Instant.parse("2026-06-02T00:15:00Z"), ZoneOffset.UTC),
        { checkNotNull(GroupId.parse(GROUP_ID)) },
        { EventId(UUID(0, 1)) },
    )

    val getGroup = GetGroup { groupId ->
        reads++
        readFailure?.let { throw it }
        saved?.takeIf { it.view.groupId == groupId }
    }

    fun reset() {
        saved = null
        appendAttempts = 0
        reads = 0
        commitFailure = null
        readFailure = null
    }
}
