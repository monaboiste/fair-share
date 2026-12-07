package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupVersionMismatchException
import fairshare.application.groups.commands.ChangeSettlementCurrency
import fairshare.application.groups.commands.ChangeSettlementCurrencyCommand
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.groups.GroupJson
import fairshare.infrastructure.rest.error.RequestProblemException
import fairshare.infrastructure.rest.error.model.ProblemType
import fairshare.infrastructure.rest.groups.api.ChangeSettlementCurrencyApi
import fairshare.infrastructure.rest.groups.model.ChangeSettlementCurrencyRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.WebRequest

@RestController
internal class ChangeSettlementCurrencyController(private val changeCurrency: ChangeSettlementCurrency) :
    ChangeSettlementCurrencyApi {
    override fun change(
        request: ChangeSettlementCurrencyRequest,
        groupId: String,
        webRequest: WebRequest,
    ): ResponseEntity<String> {
        val tag = webRequest.requireGroupTag()
        val currency = request.toCurrency()
        val id = parseGroupId(groupId)
        if (tag.groupId != id) throw GroupVersionMismatchException(id)

        val outcome = changeCurrency(ChangeSettlementCurrencyCommand(id, tag.revision, currency))
        return groupRepresentation(
            outcome.groupId,
            outcome.revision,
            GroupJson.encode(outcome.groupId, outcome.displayName, outcome.settlementCurrency),
        )
    }

    private fun WebRequest.requireGroupTag(): GroupTag {
        val values = getHeaderValues(HttpHeaders.IF_MATCH)
            ?: throw RequestProblemException(ProblemType.PRECONDITION_REQUIRED)
        return values.singleOrNull()?.let { GroupTagCodec.decode(it.trim(' ', '\t')) }
            ?: throw RequestProblemException(ProblemType.INVALID_REQUEST)
    }

    // TODO(MSZ): use GroupTagCodec
    private fun parseGroupId(value: String): GroupId = try {
        GroupId(value)
    } catch (_: IllegalArgumentException) {
        throw RequestProblemException(ProblemType.GROUP_NOT_FOUND)
    }
}
