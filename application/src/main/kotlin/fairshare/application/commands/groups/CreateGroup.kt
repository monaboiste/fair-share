package fairshare.application.commands.groups

import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.AppendResult
import fairshare.application.commands.ports.GroupReadModelProjector
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.application.groups.rejectAmbientTransaction
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.Group
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/** The caller's validated inputs for a new Group. */
public data class CreateGroupCommand(val displayName: DisplayName, val settlementCurrency: Currency)

/** Establishes a Group and returns its initial committed view and revision. */
public class CreateGroup(
    private val appendEvents: AppendEvents,
    private val projector: GroupReadModelProjector,
    private val transactions: TransactionTemplate,
    private val clock: Clock,
    private val newGroupId: () -> GroupId,
    private val newEventId: () -> EventId,
) {
    /**
     * Makes one conditional append without loading or retrying. A generated ID collision is an internal failure
     * after confirmed non-commit. Technical failures propagate unchanged and need not imply rollback.
     *
     * @throws IllegalStateException if called within an ambient transaction.
     */
    public operator fun invoke(command: CreateGroupCommand): GroupResult {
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

        val revision = try {
            transactions.execute { status ->
                check(status.isNewTransaction && !transactions.isReadOnly) {
                    "Group writes require a new physical writable transaction"
                }

                when (val append = writePort { appendEvents.append(streamId, group.revision, batch) }) {
                    is AppendResult.Appended -> {
                        val assignedRevision = GroupRevision(append.revision.value)
                        writePort { projector.project(group.id, assignedRevision, events) }
                        assignedRevision
                    }

                    AppendResult.RevisionMismatch -> {
                        status.setRollbackOnly()
                        null
                    }
                }
            }
        } catch (failure: TransactionSystemException) {
            rethrowTransactionFailure(failure)
        } catch (failure: WritePortFailure) {
            throw failure.original
        } ?: throw GroupIdCollisionException(group.id)

        return GroupResult(group.id, group.displayName, group.settlementCurrency, revision)
    }

    /**
     * Mark port failures so a checked exception is not wrapped by the template and a port's own
     * TransactionSystemException is not mistaken for a failure raised during rollback.
     */
    @Suppress("TooGenericExceptionCaught")
    private inline fun <T> writePort(operation: () -> T): T = try {
        operation()
    } catch (failure: Exception) {
        throw WritePortFailure(failure)
    }

    private fun rethrowTransactionFailure(failure: TransactionSystemException): Nothing {
        val original = when (val callbackFailure = failure.applicationException) {
            is WritePortFailure -> callbackFailure.original
            is Error -> callbackFailure
            else -> throw failure
        }
        original.addSuppressed(failure)
        throw original
    }
}

private class WritePortFailure(val original: Exception) : RuntimeException(original)
