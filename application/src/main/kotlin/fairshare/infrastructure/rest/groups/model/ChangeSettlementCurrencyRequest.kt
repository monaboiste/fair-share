package fairshare.infrastructure.rest.groups.model

import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import fairshare.domain.money.Currency
import fairshare.infrastructure.rest.error.requestInput
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern

internal class ChangeSettlementCurrencyRequest(
    @field:NotNull
    @field:Pattern(regexp = UNICODE_SCALARS)
    @param:JsonSetter(nulls = Nulls.FAIL)
    private val settlementCurrency: String? = null,
) {
    fun toCurrency(): Currency = requestInput("settlementCurrency") { Currency(checkNotNull(settlementCurrency)) }
}
