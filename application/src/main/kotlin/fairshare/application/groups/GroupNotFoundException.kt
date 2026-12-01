package fairshare.application.groups

import fairshare.domain.groups.GroupId

/** The addressed Group is absent. */
internal class GroupNotFoundException(internal val groupId: GroupId) :
    RuntimeException("Group ${groupId.value} not found") {
    internal companion object {
        /** Stable identifier for an absent addressed Group. */
        internal const val ERROR_CODE: String = "error.business.group-not-found"
    }
}
