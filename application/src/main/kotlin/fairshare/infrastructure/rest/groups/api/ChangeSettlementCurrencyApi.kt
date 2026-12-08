package fairshare.infrastructure.rest.groups.api

import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.model.ChangeSettlementCurrencyRequest

internal interface ChangeSettlementCurrencyApi {

    fun change(request: ChangeSettlementCurrencyRequest, groupId: GroupId, ifMatch: String)
}
