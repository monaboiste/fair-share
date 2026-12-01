package fairshare.infrastructure.persistence.sqlite.events

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.LoadEvents
import fairshare.domain.events.EventId
import fairshare.domain.events.EventStream
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.infrastructure.persistence.events.EncodedEvent
import fairshare.infrastructure.persistence.events.EventCodec
import fairshare.infrastructure.persistence.sqlite.requireSqliteDataSource
import fairshare.infrastructure.persistence.sqlite.requireWritableTransaction
import org.springframework.jdbc.core.ResultSetExtractor
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.sql.ResultSet
import java.time.Instant

/** SQLite event persistence. Appends participate in the caller's writable transaction. */
internal class SqliteEventStore(private val jdbc: NamedParameterJdbcTemplate, private val eventCodec: EventCodec) :
    LoadEvents,
    AppendEvents {
    private val dataSource = jdbc.requireSqliteDataSource()

    override fun load(streamId: StreamId): EventStream? {
        val parameters = mapOf("streamId" to streamId.value)
        return jdbc.query(
            SqliteEventQueries.LOAD,
            parameters,
            ResultSetExtractor { rows -> readEventStream(streamId, rows, eventCodec) },
        )
    }

    override fun append(
        streamId: StreamId,
        expectedRevision: StreamRevision,
        events: List<PendingEvent>,
    ): AppendResult {
        val batch = events.toList()
        require(batch.isNotEmpty()) { "An event append must not be empty" }
        requireWritableTransaction(dataSource)
        val encoded = batch.map { EncodedPendingEvent(it.eventId, it.recordedAt, eventCodec.encode(it.payload)) }

        val position = claim(streamId, expectedRevision, encoded.size) ?: return AppendResult.RevisionMismatch
        insertEvents(streamId, position, encoded)
        return AppendResult.Appended(position.revision)
    }

    /**
     * Reserves a contiguous sequence range at the next revision within the append transaction.
     * Returns `null` without changing stream metadata if the expected revision does not match.
     */
    private fun claim(streamId: StreamId, expectedRevision: StreamRevision, batchSize: Int): ClaimedPosition? {
        val creating = expectedRevision == StreamRevision.INITIAL
        val sql = if (creating) SqliteEventQueries.CREATE else SqliteEventQueries.ADVANCE
        val parameters = mapOf(
            "streamId" to streamId.value,
            "expectedRevision" to expectedRevision.value,
            "batchSize" to batchSize,
        )
        return jdbc.query(sql, parameters, ResultSetExtractor { rows -> readClaimedPosition(rows, batchSize) })
    }

    private fun readClaimedPosition(rows: ResultSet, batchSize: Int): ClaimedPosition? {
        if (!rows.next()) return null
        return ClaimedPosition(
            StreamRevision(rows.getLong("revision")),
            rows.getLong("last_sequence") - batchSize + 1,
        )
    }

    private fun insertEvents(streamId: StreamId, position: ClaimedPosition, events: List<EncodedPendingEvent>) {
        for ((index, event) in events.withIndex()) {
            val parameters = mapOf(
                "eventId" to event.eventId.value.toString(),
                "streamId" to streamId.value,
                "sequence" to position.firstSequence + index,
                "revision" to position.revision.value,
                "recordedAt" to event.recordedAt.toString(),
                "eventType" to event.encoded.type,
                "eventVersion" to event.encoded.version,
                "payload" to event.encoded.payload,
            )
            check(jdbc.update(SqliteEventQueries.INSERT, parameters) == 1) {
                "An event insert must persist exactly one row"
            }
        }
    }

    private class ClaimedPosition(val revision: StreamRevision, val firstSequence: Long)

    private class EncodedPendingEvent(val eventId: EventId, val recordedAt: Instant, val encoded: EncodedEvent)
}
