package fairshare.acceptance.client

import tools.jackson.databind.JsonNode

internal data class CreateGroupRequest(val displayName: String, val settlementCurrency: String)

internal data class CreateGroupResponse(val groupId: String)

internal data class GroupResponse(
    val groupId: String,
    val displayName: String,
    val settlementCurrency: String,
    val participants: List<JsonNode>,
)
