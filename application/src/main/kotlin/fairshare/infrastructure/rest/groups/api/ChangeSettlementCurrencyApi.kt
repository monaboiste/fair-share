package fairshare.infrastructure.rest.groups.api

import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.model.ChangeSettlementCurrencyRequest
import org.springframework.web.context.request.WebRequest

internal interface ChangeSettlementCurrencyApi {

    fun change(request: ChangeSettlementCurrencyRequest, groupId: GroupId, webRequest: WebRequest)
}
