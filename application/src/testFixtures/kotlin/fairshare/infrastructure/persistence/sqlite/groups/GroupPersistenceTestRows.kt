package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

internal val groupViewJson: JsonMapper = JsonMapper.builder().build()

internal fun groupViewDocument(groupId: GroupId, event: GroupEstablished): ObjectNode =
    groupViewJson.createObjectNode().apply {
        put("groupId", groupId.value)
        put("displayName", event.displayName.value)
        put("settlementCurrency", event.settlementCurrency.code)
        putArray("participants")
    }

internal fun NamedParameterJdbcTemplate.insertGroupStream(groupId: GroupId, revision: Long = 1) {
    update(
        "INSERT INTO event_stream (stream_id, revision, last_sequence) VALUES (:id, :revision, :revision)",
        mapOf("id" to groupId.value, "revision" to revision),
    )
}

internal fun NamedParameterJdbcTemplate.insertGroupView(groupId: GroupId, data: String, revision: Long = 1) {
    update(
        "INSERT INTO group_view (group_id, revision, data) VALUES (:id, :revision, :data)",
        mapOf("id" to groupId.value, "revision" to revision, "data" to data),
    )
}
