package fairshare.application.groups

import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency

/** The full Group view at this slice's committed revision. */
public data class GroupResult(
    val groupId: GroupId,
    val displayName: DisplayName,
    val settlementCurrency: Currency,
    val revision: GroupRevision,
)

internal data class GroupView(val groupId: GroupId, val displayName: DisplayName, val settlementCurrency: Currency)

/** The strictly positive revision of an existing Group. */
@JvmInline
public value class GroupRevision(public val value: Long) {
    init {
        require(value > 0L) { "Group revision must be positive" }
    }
}
