package fairshare.infrastructure.rest.groups.model

internal data class GroupResponse(
    val groupId: String,
    val displayName: String,
    val settlementCurrency: String,
    val participants: List<Nothing> = emptyList(),
)
