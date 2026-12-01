package fairshare.application.groups.commands

import fairshare.application.groups.GroupRevision
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId
import org.springframework.transaction.support.TransactionSynchronizationManager

internal class RecordingGroupReadModelProjector(private val failure: Exception?, private val onProject: () -> Unit) :
    GroupReadModelProjector {
    data class Invocation(
        val groupId: GroupId,
        val revision: GroupRevision,
        val events: List<GroupEvent>,
        val transactionActive: Boolean,
    )

    private val recordedInvocations = mutableListOf<Invocation>()
    val invocations: List<Invocation> get() = recordedInvocations.toList()

    override fun project(groupId: GroupId, revision: GroupRevision, events: List<GroupEvent>) {
        recordedInvocations += Invocation(
            groupId,
            revision,
            events.toList(),
            TransactionSynchronizationManager.isActualTransactionActive(),
        )
        onProject()
        failure?.let { throw it }
    }
}
