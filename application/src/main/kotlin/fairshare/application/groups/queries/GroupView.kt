package fairshare.application.groups.queries

import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupId

/** A committed Group JSON representation and its identifying metadata. */
internal data class GroupView(val groupId: GroupId, val revision: StreamRevision, val data: String) {
    init {
        require(revision != StreamRevision.INITIAL) { "Group view requires an existing stream" }
    }
}
