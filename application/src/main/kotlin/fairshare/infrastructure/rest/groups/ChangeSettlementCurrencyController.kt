package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupVersionMismatchException
import fairshare.application.groups.commands.ChangeSettlementCurrency
import fairshare.application.groups.commands.ChangeSettlementCurrencyCommand
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.error.RequestProblemException
import fairshare.infrastructure.rest.error.model.ProblemType
import fairshare.infrastructure.rest.groups.api.ChangeSettlementCurrencyApi
import fairshare.infrastructure.rest.groups.model.ChangeSettlementCurrencyRequest
import org.springframework.http.HttpHeaders
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.WebRequest

@RestController
internal class ChangeSettlementCurrencyController(private val changeCurrency: ChangeSettlementCurrency) :
    ChangeSettlementCurrencyApi {
    override fun change(request: ChangeSettlementCurrencyRequest, groupId: GroupId, webRequest: WebRequest) {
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
