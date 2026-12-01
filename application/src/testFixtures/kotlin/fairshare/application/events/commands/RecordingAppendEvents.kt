package fairshare.application.events.commands

import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision

/** Records each append before evaluating its result; by default, assigns revision one. */
class RecordingAppendEvents(private val outcome: () -> AppendResult = { AppendResult.Appended(StreamRevision(1)) }) :
    AppendEvents {
    /** The stream, expected revision, and batch supplied in one append. */
    data class Invocation(val streamId: StreamId, val expectedRevision: StreamRevision, val events: List<PendingEvent>)

    private val recordedInvocations = mutableListOf<Invocation>()

    /** A snapshot of the append invocations, including attempts that failed. */
    val invocations: List<Invocation> get() = recordedInvocations.toList()

    override fun append(
        streamId: StreamId,
        expectedRevision: StreamRevision,
        events: List<PendingEvent>,
    ): AppendResult {
        recordedInvocations += Invocation(streamId, expectedRevision, events.toList())
        return outcome()
    }
}
