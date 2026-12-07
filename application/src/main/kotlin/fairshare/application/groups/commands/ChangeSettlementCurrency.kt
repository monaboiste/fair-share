package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.LoadEvents
import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupVersionMismatchException
import fairshare.application.transactions.rejectAmbientTransaction
import fairshare.domain.events.EventId
import fairshare.domain.events.EventStream
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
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

/** The local state and revision from this command's commit, or its verified snapshot for a no-op. */
internal data class ChangeSettlementCurrencyOutcome(
    val groupId: GroupId,
    val displayName: DisplayName,
    val settlementCurrency: Currency,
    val revision: StreamRevision,
)

/** Changes a Group's Settlement currency without overwriting concurrent changes. */
internal class ChangeSettlementCurrency(
    private val loadEvents: LoadEvents,
    private val appendEvents: AppendEvents,
    private val projector: GroupReadModelProjector,
    private val tx: TransactionOperations,
    private val clock: Clock,
) {
    /**
     * Verifies one snapshot, then changes the Settlement currency and returns only after confirmed commit.
     * Retaining the currency returns the verified snapshot without opening a write transaction.
     * Invalid history and technical failures are not precondition failures; nothing is retried.
     *
     * @throws GroupNotFoundException if the stream does not exist.
     * @throws GroupVersionMismatchException if the expected revision does not match at load or append.
     * @throws IllegalStateException if called within an ambient transaction or if recorded history is invalid.
     */
    operator fun invoke(command: ChangeSettlementCurrencyCommand): ChangeSettlementCurrencyOutcome {
        rejectAmbientTransaction()

        val streamId = StreamId(command.groupId.value)
        val snapshot = loadEvents.load(streamId) ?: throw GroupNotFoundException(command.groupId)
        val group = snapshot.rehydrateGroup(command.groupId, streamId)
        if (group.revision != command.expectedRevision) throw GroupVersionMismatchException(group.id)

        group.changeSettlementCurrency(command.settlementCurrency)
        val events = group.drainPendingEvents()
        if (events.isEmpty()) return group.currencyOutcome(group.revision)

        return group.currencyOutcome(commit(streamId, group, events))
    }

    private fun commit(streamId: StreamId, group: Group, events: List<GroupEvent>): StreamRevision {
        val recordedAt = clock.instant()
        val batch = events.map { event -> PendingEvent(EventId.random(), recordedAt, event) }
        return tx.execute { status ->
            when (val append = appendEvents.append(streamId, group.revision, batch)) {
                is AppendResult.Appended -> {
                    projector.project(group.id, append.revision, events)
                    append.revision
                }

                AppendResult.RevisionMismatch -> {
                    status.setRollbackOnly()
                    null
                }
            }
        } ?: throw GroupVersionMismatchException(group.id)
    }
}

private fun Group.currencyOutcome(revision: StreamRevision): ChangeSettlementCurrencyOutcome =
    ChangeSettlementCurrencyOutcome(id, displayName, settlementCurrency, revision)

private fun EventStream.rehydrateGroup(groupId: GroupId, expectedStreamId: StreamId): Group {
    check(streamId == expectedStreamId) {
        "Expected Group stream ${expectedStreamId.value}, got ${streamId.value}"
    }
    val facts = events.map { event ->
        val payload = event.payload
        check(payload is GroupEvent) {
            "Expected Group event in stream ${streamId.value}, sequence ${event.sequence}, event ${event.eventId.value}"
        }
        payload
    }
    return try {
        Group.rehydrate(groupId, revision, facts)
    } catch (failure: GroupReplayException) {
        val event = events[(failure.sequence - 1).toInt()]
        throw IllegalStateException(
            "Invalid Group history in stream ${streamId.value}, sequence ${event.sequence}, " +
                "event ${event.eventId.value}",
            failure,
        )
    }
}
