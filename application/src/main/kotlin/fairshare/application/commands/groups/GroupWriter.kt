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
        val streamId = StreamId(view.groupId.value.toString())
        return try {
            transactions.execute { status ->
                check(status.isNewTransaction && !transactions.isReadOnly) {
                    "Group writes require a new physical writable transaction"
                }
                val written = appendAndSave(streamId, expectedRevision, events, view)
                if (written == null) status.setRollbackOnly()
                written
            }
        } catch (failure: TransactionSystemException) {
            throw writeFailure(failure)
        } catch (failure: CheckedWriteFailure) {
            throw failure.original
        }
    }

    private fun writeFailure(failure: TransactionSystemException): Throwable {
        val original = failure.applicationException ?: return failure
        val portFailure = (original as? CheckedWriteFailure)?.original ?: original
        return portFailure.also { it.addSuppressed(failure) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun appendAndSave(
        streamId: StreamId,
        expectedRevision: StreamRevision,
        events: List<PendingEvent>,
        view: GroupView,
    ): GroupResult? = try {
        when (val append = appendEvents.append(streamId, expectedRevision, events)) {
            is AppendResult.Appended -> GroupResult(
                view,
                GroupRevision(append.revision.value),
            ).also(saveGroupView::save)

            AppendResult.RevisionMismatch -> null
        }
    } catch (failure: RuntimeException) {
        throw failure
    } catch (failure: Exception) {
        throw CheckedWriteFailure(failure)
    }
}

private class CheckedWriteFailure(val original: Exception) : RuntimeException(original)
