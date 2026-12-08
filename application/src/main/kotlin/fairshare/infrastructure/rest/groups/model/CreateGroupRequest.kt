package fairshare.infrastructure.rest.groups.model

import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import fairshare.application.groups.commands.EstablishGroupCommand
import fairshare.domain.groups.DisplayName
import fairshare.domain.money.Currency
import fairshare.infrastructure.rest.error.requestInput
import jakarta.validation.constraints.NotNull

internal class CreateGroupRequest(
    @field:NotNull
    @param:JsonSetter(nulls = Nulls.FAIL)
    private val displayName: String? = null,
    @field:NotNull
    @param:JsonSetter(nulls = Nulls.FAIL)
    private val settlementCurrency: String? = null,
) {
    fun toCommand(): EstablishGroupCommand = EstablishGroupCommand(
        displayName = requestInput("displayName") { DisplayName(checkNotNull(displayName)) },
        settlementCurrency = requestInput("settlementCurrency") { Currency(checkNotNull(settlementCurrency)) },
    )
}
