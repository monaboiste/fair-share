package fairshare.infrastructure.persistence.sqlite.events

import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.LoadEvents
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.infrastructure.persistence.events.EventCodec
import fairshare.infrastructure.persistence.sqlite.config.SqliteConfiguration
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.TransactionTemplate
import javax.sql.DataSource

internal fun testEventStore(source: DataSource, codec: EventCodec = TestEventCodec()): TestEventStore =
    TestEventStore(SqliteEventStore(NamedParameterJdbcTemplate(source), codec), testTransactions(source))

internal fun testTransactions(source: DataSource): TransactionTemplate =
    SqliteConfiguration().run { transactionTemplate(transactionManager(source)) }

/** Caller-owned coordination for append-only persistence tests. */
internal class TestEventStore(private val store: SqliteEventStore, private val transactions: TransactionTemplate) :
    LoadEvents by store {
    fun append(streamId: StreamId, expectedRevision: StreamRevision, events: List<PendingEvent>): AppendResult = try {
        val outcome = transactions.execute { status ->
            check(status.isNewTransaction)
            val result = store.append(streamId, expectedRevision, events)
            if (result == AppendResult.RevisionMismatch) status.setRollbackOnly()
            result
        }
        checkNotNull(outcome)
    } catch (rollback: TransactionSystemException) {
        val original = rollback.applicationException ?: throw rollback
        original.addSuppressed(rollback.cause ?: rollback)
        throw original
    }
}
