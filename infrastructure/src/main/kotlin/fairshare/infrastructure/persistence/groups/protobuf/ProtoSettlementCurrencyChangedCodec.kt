package fairshare.infrastructure.persistence.groups.protobuf

import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.events.EncodedEvent
import fairshare.infrastructure.persistence.events.protobuf.ProtoEventTypeCodec
import fairshare.infrastructure.persistence.events.protobuf.requireNoUnknownFields
import fairshare.infrastructure.persistence.groups.protobuf.generated.SettlementCurrencyChangedV1

internal object ProtoSettlementCurrencyChangedCodec : ProtoEventTypeCodec<SettlementCurrencyChanged>() {
    override val eventClass = SettlementCurrencyChanged::class.java
    override val eventType = "settlement-currency-changed"

    override fun encode(event: SettlementCurrencyChanged): EncodedEvent {
        val payload = SettlementCurrencyChangedV1.newBuilder()
            .setSettlementCurrency(event.settlementCurrency.code)
            .build()
        return EncodedEvent(eventType, 1, payload.toByteArray())
    }

    override fun decodePayload(version: Int, payload: ByteArray): SettlementCurrencyChanged = when (version) {
        1 -> decodeV1(payload)
        else -> unsupportedVersion(version)
    }

    private fun decodeV1(bytes: ByteArray): SettlementCurrencyChanged {
        val payload = SettlementCurrencyChangedV1.parseFrom(bytes)
        payload.requireNoUnknownFields()
        require(payload.hasSettlementCurrency()) { "Missing settlement-currency-changed v1 Settlement currency" }
        return SettlementCurrencyChanged(Currency.of(payload.settlementCurrency))
    }
}
