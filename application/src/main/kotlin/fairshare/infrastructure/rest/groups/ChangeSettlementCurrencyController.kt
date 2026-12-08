package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupVersionMismatchException
import fairshare.application.groups.commands.ChangeSettlementCurrency
import fairshare.application.groups.commands.ChangeSettlementCurrencyCommand
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.error.RequestProblemException
import fairshare.infrastructure.rest.error.model.ProblemType
import fairshare.infrastructure.rest.groups.api.ChangeSettlementCurrencyApi
import fairshare.infrastructure.rest.groups.model.ChangeSettlementCurrencyRequest
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.WebRequest

@RestController
internal class ChangeSettlementCurrencyController(private val changeCurrency: ChangeSettlementCurrency) :
    ChangeSettlementCurrencyApi {

    @PatchMapping(
        "/groups/{groupId}/currency",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
    )
    @ResponseStatus(HttpStatus.NO_CONTENT)
    override fun change(
        @Valid @RequestBody request: ChangeSettlementCurrencyRequest,
        @PathVariable("groupId") groupId: GroupId,
        webRequest: WebRequest,
    ) {
        val tag = webRequest.requireGroupTag()
        if (tag.groupId != groupId) {
            throw GroupVersionMismatchException(groupId)
        }
        val currency = request.toCurrency()

        changeCurrency(ChangeSettlementCurrencyCommand(groupId, tag.revision, currency))
    }

    // TODO(MSZ)
    private fun WebRequest.requireGroupTag(): GroupTag {
        val values = getHeaderValues(HttpHeaders.IF_MATCH)
            ?: throw RequestProblemException(ProblemType.PRECONDITION_REQUIRED)
        return values.singleOrNull()?.let { GroupTagCodec.decode(it.trim(' ', '\t')) }
            ?: throw RequestProblemException(ProblemType.INVALID_REQUEST)
    }
}
