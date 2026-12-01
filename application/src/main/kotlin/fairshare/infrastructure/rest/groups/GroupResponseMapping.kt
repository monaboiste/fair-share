package fairshare.infrastructure.rest.groups

import fairshare.application.groups.queries.GroupView
import fairshare.infrastructure.rest.groups.model.GroupResponse

internal fun GroupView.toResponse(): GroupResponse = GroupResponse(
    groupId = groupId.value,
    displayName = displayName.value,
    settlementCurrency = settlementCurrency.code,
)
