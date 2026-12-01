package fairshare.application.events.commands

import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import org.springframework.transaction.support.TransactionSynchronizationManager

internal class RecordingAppendEvents(private val outcome: () -> AppendResult, private val onAppend: () -> Unit) :
    AppendEvents {
    data class Invocation(
        val streamId: StreamId,
        val expectedRevision: StreamRevision,
        val events: List<PendingEvent>,
        val transactionActive: Boolean,
    )

    private val recordedInvocations = mutableListOf<Invocation>()
    val invocations: List<Invocation> get() = recordedInvocations.toList()

    override fun append(
        streamId: StreamId,
        expectedRevision: StreamRevision,
        events: List<PendingEvent>,
    ): AppendResult {
        recordedInvocations += Invocation(
            streamId,
            expectedRevision,
            events.toList(),
            TransactionSynchronizationManager.isActualTransactionActive(),
        )
        onAppend()
        return outcome()
    }
}
