package fairshare.application.commands.groups

import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.AppendResult
import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.application.groups.GroupView
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.TransactionTemplate

internal class GroupWriter(
    private val appendEvents: AppendEvents,
    private val saveGroupView: SaveGroupView,
    private val transactions: TransactionTemplate,
) {
    fun write(view: GroupView, expectedRevision: StreamRevision, events: List<PendingEvent>): GroupResult? {
        val streamId = StreamId(view.groupId.value)
        return try {
            transactions.execute { status ->
                check(status.isNewTransaction && !transactions.isReadOnly) {
                    "Group writes require a new physical writable transaction"
                }

                when (val append = writePort { appendEvents.append(streamId, expectedRevision, events) }) {
                    is AppendResult.Appended -> {
                        val result = GroupResult(
                            view.groupId,
                            view.displayName,
                            view.settlementCurrency,
                            GroupRevision(append.revision.value),
                        )
                        writePort { saveGroupView.save(result) }
                        result
                    }

                    AppendResult.RevisionMismatch -> {
                        status.setRollbackOnly()
                        null
                    }
                }
            }
        } catch (failure: TransactionSystemException) {
            throw originalWithRollbackFailure(failure)
        } catch (failure: WritePortFailure) {
            throw failure.original
        }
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

    private fun originalWithRollbackFailure(failure: TransactionSystemException): Throwable {
        val original = when (val callbackFailure = failure.applicationException) {
            is WritePortFailure -> callbackFailure.original
            is Error -> callbackFailure
            else -> return failure
        }
        return original.also { it.addSuppressed(failure) }
    }
}

private class WritePortFailure(val original: Exception) : RuntimeException(original)
