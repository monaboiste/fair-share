package fairshare.application.groups.queries

import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency

/** A committed Group read model at its corresponding stream revision. */
internal data class GroupView(
    val groupId: GroupId,
    val displayName: DisplayName,
    val settlementCurrency: Currency,
    val revision: StreamRevision,
) {
    init {
        require(revision != StreamRevision.INITIAL) { "Group view requires an existing stream" }
    }
}
