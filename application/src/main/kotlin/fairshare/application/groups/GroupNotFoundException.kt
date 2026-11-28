package fairshare.application.groups

import fairshare.domain.groups.GroupId

/** The addressed Group is absent. */
public class GroupNotFoundException(public val groupId: GroupId) :
    RuntimeException("Group ${groupId.value} not found") {
    public companion object {
        /** Stable identifier for an absent addressed Group. */
        public const val ERROR_CODE: String = "error.business.group-not-found"
    }
}
