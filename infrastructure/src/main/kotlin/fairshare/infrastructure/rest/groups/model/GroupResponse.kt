package fairshare.infrastructure.rest.groups.model

internal class GroupResponse(val groupId: String, val displayName: String, val settlementCurrency: String) {
    val participants: List<Nothing> get() = emptyList()
}
