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
internal data class EstablishGroupCommand(val displayName: DisplayName, val settlementCurrency: Currency)

/** Establishes a Group and returns its identifier only after the transaction commits successfully. */
internal class EstablishGroup(
    private val stream: AppendEvents,
    private val projector: GroupReadModelProjector,
    private val tx: TransactionOperations,
    private val clock: Clock,
) {
    /**
     * Makes one conditional append without loading or retrying. A generated ID collision is an internal failure
     * after confirmed non-commit. The configured transaction operations determine how technical failures propagate.
     *
     * @throws IllegalStateException if called within an ambient transaction.
     */
    internal operator fun invoke(command: EstablishGroupCommand): GroupId {
        rejectAmbientTransaction()

        val group = Group.establish(
            id = GroupId.random(),
            displayName = command.displayName,
            settlementCurrency = command.settlementCurrency,
        )
        val events = group.drainPendingEvents()
        val recordedAt = clock.instant()
        val batch = events.map { event -> PendingEvent(EventId.random(), recordedAt, event) }
        val streamId = StreamId(group.id.value)

        return tx.execute { status ->
            when (val append = stream.append(streamId, group.revision, batch)) {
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
