package fairshare.infrastructure.rest.groups.api

import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.model.ChangeSettlementCurrencyRequest
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.context.request.WebRequest

internal interface ChangeSettlementCurrencyApi {
    @PatchMapping(
        "/groups/{groupId}/currency",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
    )
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun change(
        @Valid @RequestBody request: ChangeSettlementCurrencyRequest,
        @PathVariable("groupId") groupId: GroupId,
        webRequest: WebRequest,
    )
}
