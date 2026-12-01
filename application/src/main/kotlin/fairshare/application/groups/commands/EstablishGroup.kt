package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.AppendResult
import fairshare.application.transactions.rejectAmbientTransaction
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.Group
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import org.springframework.transaction.support.TransactionOperations
import java.time.Clock

/** The caller's validated inputs for a new Group. */
public data class EstablishGroupCommand(val displayName: DisplayName, val settlementCurrency: Currency)

/** Establishes a Group and returns its identifier only after the transaction commits successfully. */
public class EstablishGroup(
    private val appendEvents: AppendEvents,
    private val projector: GroupReadModelProjector,
    private val tx: TransactionOperations,
    private val clock: Clock,
    private val newGroupId: () -> GroupId,
    private val newEventId: () -> EventId,
) {
    /**
     * Makes one conditional append without loading or retrying. A generated ID collision is an internal failure
     * after confirmed non-commit. The configured transaction operations determine how technical failures propagate.
     *
     * @throws IllegalStateException if called within an ambient transaction.
     */
    public operator fun invoke(command: EstablishGroupCommand): GroupId {
        rejectAmbientTransaction()

        val group = Group.establish(
            id = newGroupId(),
            displayName = command.displayName,
            settlementCurrency = command.settlementCurrency,
        )
        val events = group.drainPendingEvents()
        val recordedAt = clock.instant()
        val batch = events.map { event -> PendingEvent(newEventId(), recordedAt, event) }
        val streamId = StreamId(group.id.value)

        return tx.execute { status ->
            when (val append = appendEvents.append(streamId, group.revision, batch)) {
                is AppendResult.Appended -> {
                    projector.project(group.id, append.revision, events)
                    group.id
                }

                AppendResult.RevisionMismatch -> {
                    status.setRollbackOnly()
                    null
                }
            }
        } ?: throw GroupIdCollisionException(group.id)
    }
}
