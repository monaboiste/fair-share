package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.LoadEvents
import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupVersionMismatchException
import fairshare.application.transactions.rejectAmbientTransaction
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.Group
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.GroupReplayException
import fairshare.domain.money.Currency
import org.springframework.transaction.support.TransactionOperations
import java.time.Clock

/** Changes one existing Group against the caller's observed revision. */
internal data class ChangeSettlementCurrencyCommand(
    val groupId: GroupId,
    val expectedRevision: StreamRevision,
    val settlementCurrency: Currency,
) {
    init {
        require(expectedRevision != StreamRevision.INITIAL) { "A Group precondition requires a positive revision" }
    }
}

/** Changes a Group's Settlement currency without overwriting concurrent changes. */
internal class ChangeSettlementCurrency(
    private val loadEvents: LoadEvents,
    private val appendEvents: AppendEvents,
    private val projector: GroupReadModelProjector,
    private val tx: TransactionOperations,
    private val clock: Clock,
) {
    /**
     * Verifies one snapshot and completes a currency change only after confirmed commit.
     * Retaining the currency completes without opening a write transaction.
     * Invalid history and technical failures are not precondition failures; nothing is retried.
     *
     * @throws GroupNotFoundException if the stream does not exist.
     * @throws GroupVersionMismatchException if the expected revision does not match at load or append.
     * @throws GroupReplayException if a recorded Group transition is invalid.
     * @throws IllegalStateException if called within an ambient transaction or if the loaded stream is inconsistent.
     */
    operator fun invoke(command: ChangeSettlementCurrencyCommand) {
        rejectAmbientTransaction()

        val group = loadVerifiedGroup(command.groupId)
        if (group.revision != command.expectedRevision) {
            throw GroupVersionMismatchException(group.id)
        }

        group.changeSettlementCurrency(command.settlementCurrency)
        val events = group.drainPendingEvents()

        if (events.isEmpty()) {
            return
        }

        val streamId = StreamId(group.id.value)
        val recordedAt = clock.instant()
        val batch = events.map { event -> PendingEvent(EventId.random(), recordedAt, event) }
        val appended = tx.execute { status ->
            when (val append = appendEvents.append(streamId, group.revision, batch)) {
                is AppendResult.Appended -> {
                    projector.project(group.id, append.revision, events)
                    true
                }

                AppendResult.RevisionMismatch -> {
                    status.setRollbackOnly()
                    false
                }
            }
        }
        if (!appended) {
            throw GroupVersionMismatchException(group.id)
        }
    }

    private fun loadVerifiedGroup(groupId: GroupId): Group {
        val streamId = StreamId(groupId.value)
        val stream = loadEvents.load(streamId) ?: throw GroupNotFoundException(groupId)
        check(stream.streamId == streamId) {
            "Expected Group stream ${streamId.value}, got ${stream.streamId.value}"
        }

        val facts = stream.events.map { event ->
            val payload = event.payload
            check(payload is GroupEvent) {
                "Expected Group event in stream ${streamId.value}, sequence ${event.sequence}, " +
                    "event ${event.eventId.value}"
            }
            payload
        }
        return Group.rehydrate(groupId, stream.revision, facts)
    }
}
