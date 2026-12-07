package fairshare.infrastructure.rest.groups.api

import fairshare.infrastructure.rest.groups.model.ChangeSettlementCurrencyRequest
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.context.request.WebRequest

internal interface ChangeSettlementCurrencyApi {
    @PatchMapping(
        "/groups/{groupId}/currency",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun change(
        @Valid @RequestBody request: ChangeSettlementCurrencyRequest,
        @PathVariable("groupId") groupId: String,
        webRequest: WebRequest,
    ): ResponseEntity<String>
}
