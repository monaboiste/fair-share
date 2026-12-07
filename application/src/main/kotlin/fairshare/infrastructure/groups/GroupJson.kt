package fairshare.infrastructure.groups

import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import tools.jackson.core.json.JsonWriteFeature
import tools.jackson.databind.json.JsonMapper

/** Encodes the g2 Group representation, including the escaping of SQLite's original materialized JSON. */
internal object GroupJson {
    private val mapper = JsonMapper.builder()
        .disable(JsonWriteFeature.WRITE_HEX_UPPER_CASE, JsonWriteFeature.ESCAPE_FORWARD_SLASHES)
        .build()

    fun encode(groupId: GroupId, displayName: DisplayName, settlementCurrency: Currency): String =
        mapper.writeValueAsString(
            mapper.createObjectNode().apply {
                put("groupId", groupId.value)
                put("displayName", displayName.value)
                put("settlementCurrency", settlementCurrency.code)
                putArray("participants")
            },
        )
}
