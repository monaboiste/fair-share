package fairshare.application.groups

import fairshare.domain.groups.GroupDisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency

/** The full Group view at this slice's committed revision. */
public data class GroupResult(val view: GroupView, val revision: GroupRevision)

/** The current Group representation, independent of persistence and transport. */
public data class GroupView(val groupId: GroupId, val displayName: GroupDisplayName, val settlementCurrency: Currency)

/** The strictly positive revision of an existing Group. */
@JvmInline
public value class GroupRevision(public val value: Long) {
    init {
        require(value > 0L) { "Group revision must be positive" }
    }
}
