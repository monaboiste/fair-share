package fairshare.infrastructure.persistence.sqlite.events

import fairshare.domain.events.EventEnvelope
import fairshare.domain.events.EventId
import fairshare.domain.events.EventStream
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.infrastructure.persistence.events.EncodedEvent
import fairshare.infrastructure.persistence.events.EventCodec
import java.sql.ResultSet
import java.time.DateTimeException
import java.time.Instant
import java.util.UUID

internal fun readEventStream(streamId: StreamId, rows: ResultSet, codec: EventCodec): EventStream? {
    if (!rows.next()) return null

    try {
        val revision = StreamRevision(rows.getLong("stream_revision"))
        val lastSequence = rows.getLong("last_sequence")
        val events = mutableListOf<EventEnvelope>()
        do {
            val eventId = rows.getString("event_id")
            if (eventId != null) events += readEvent(streamId, eventId, rows, codec)
        } while (rows.next())

        val stream = EventStream(streamId, revision, events)
        require(stream.events.last().sequence == lastSequence) {
            "Stream metadata does not match the final event sequence"
        }
        return stream
    } catch (failure: IllegalArgumentException) {
        throw InvalidEventHistoryException("Invalid history for stream ${streamId.value}", failure)
    }
}

private fun readEvent(streamId: StreamId, eventId: String, rows: ResultSet, codec: EventCodec): EventEnvelope {
    val sequence = rows.getLong("sequence")
    val type = rows.getString("event_type")
    val version = rows.getLong("event_version")
    fun invalidHistory(cause: RuntimeException): InvalidEventHistoryException = InvalidEventHistoryException(
        "Invalid history for stream ${streamId.value}, sequence $sequence, event $eventId ($type v$version)",
        cause,
    )

    try {
        val uuid = UUID.fromString(eventId)
        require(uuid.toString() == eventId) { "Event ID is not a canonical UUID" }
        require(version in 1L..Int.MAX_VALUE.toLong()) { "Event format version is out of range" }
        val encoded = EncodedEvent(type, version.toInt(), rows.getBytes("payload"))
        return EventEnvelope(
            eventId = EventId(uuid),
            streamId = streamId,
            sequence = sequence,
            revision = StreamRevision(rows.getLong("revision")),
            recordedAt = Instant.parse(rows.getString("recorded_at")),
            payload = codec.decode(encoded),
        )
    } catch (failure: IllegalArgumentException) {
        throw invalidHistory(failure)
    } catch (failure: DateTimeException) {
        throw invalidHistory(failure)
    }
}
