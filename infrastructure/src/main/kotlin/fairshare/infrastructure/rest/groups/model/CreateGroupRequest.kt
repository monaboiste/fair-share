package fairshare.infrastructure.rest.groups.model

import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import fairshare.application.commands.groups.CreateGroupCommand
import fairshare.domain.groups.GroupDisplayName
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern

private const val UNICODE_SCALARS = "[^\\uD800-\\uDFFF]*"

internal class CreateGroupRequest(
    @field:NotNull
    @field:Pattern(regexp = UNICODE_SCALARS)
    @param:JsonSetter(nulls = Nulls.FAIL)
    private val displayName: String? = null,
    @field:NotNull
    @field:Pattern(regexp = UNICODE_SCALARS)
    @param:JsonSetter(nulls = Nulls.FAIL)
    private val settlementCurrency: String? = null,
) {
    fun toCommand(): CreateGroupCommand = CreateGroupCommand(
        displayName = groupInput("displayName") { GroupDisplayName.of(checkNotNull(displayName)) },
        settlementCurrency = groupInput("settlementCurrency") { Currency.of(checkNotNull(settlementCurrency)) },
    )
}

private fun <T> groupInput(field: String, factory: () -> T): T = try {
    factory()
} catch (cause: InvalidInputException) {
    throw InvalidGroupRequestException(field, cause)
}
