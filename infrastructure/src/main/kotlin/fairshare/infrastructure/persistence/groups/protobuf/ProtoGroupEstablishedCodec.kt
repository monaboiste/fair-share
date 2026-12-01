package fairshare.infrastructure.persistence.groups.protobuf

import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.events.EncodedEvent
import fairshare.infrastructure.persistence.events.protobuf.ProtoEventTypeCodec
import fairshare.infrastructure.persistence.events.protobuf.requireNoUnknownFields
import fairshare.infrastructure.persistence.events.protobuf.requireValidUtf8
import fairshare.infrastructure.persistence.groups.protobuf.generated.GroupEstablishedV1

internal object ProtoGroupEstablishedCodec : ProtoEventTypeCodec<GroupEstablished>() {
    override val eventClass = GroupEstablished::class.java
    override val eventType = "group-established"

    override fun encode(event: GroupEstablished): EncodedEvent {
        val payload = GroupEstablishedV1.newBuilder()
            .setDisplayName(event.displayName.value.requireValidUtf8())
            .setSettlementCurrency(event.settlementCurrency.code)
            .build()
        return EncodedEvent(eventType, 1, payload.toByteArray())
    }

    override fun decodePayload(version: Int, payload: ByteArray): GroupEstablished = when (version) {
        1 -> decodeV1(payload)
        else -> unsupportedVersion(version)
    }

    private fun decodeV1(bytes: ByteArray): GroupEstablished {
        val payload = GroupEstablishedV1.parseFrom(bytes)
        payload.requireNoUnknownFields()
        require(payload.hasDisplayName()) { "Missing group-established v1 display name" }
        require(payload.hasSettlementCurrency()) { "Missing group-established v1 Settlement currency" }
        return GroupEstablished(DisplayName(payload.displayName), Currency.of(payload.settlementCurrency))
    }
}
