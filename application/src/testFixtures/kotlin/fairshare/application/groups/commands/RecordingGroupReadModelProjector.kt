package fairshare.application.groups.commands

import fairshare.application.groups.GroupRevision
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId

/** Records the facts and revision supplied to each Group projection. */
class RecordingGroupReadModelProjector : GroupReadModelProjector {
    /** The Group, assigned revision, and facts supplied in one projection. */
    data class Invocation(val groupId: GroupId, val revision: GroupRevision, val events: List<GroupEvent>)

    private val recordedInvocations = mutableListOf<Invocation>()

    /** A snapshot of the projection invocations. */
    val invocations: List<Invocation> get() = recordedInvocations.toList()

    override fun project(groupId: GroupId, revision: GroupRevision, events: List<GroupEvent>) {
        recordedInvocations += Invocation(groupId, revision, events.toList())
    }
}
