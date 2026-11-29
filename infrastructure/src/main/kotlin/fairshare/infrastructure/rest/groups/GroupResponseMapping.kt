package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupResult
import fairshare.infrastructure.rest.groups.model.GroupResponse

internal fun GroupResult.toResponse(): GroupResponse = GroupResponse(
    groupId = groupId.value,
    displayName = displayName.value,
    settlementCurrency = settlementCurrency.code,
)
