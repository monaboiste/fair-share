package fairshare.infrastructure.persistence.sqlite.events

import com.google.protobuf.InvalidProtocolBufferException
import fairshare.domain.events.DomainEvent
import fairshare.domain.groups.GroupCreated
import fairshare.domain.groups.GroupDisplayName
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.infrastructure.persistence.sqlite.events.protobuf.GroupCreatedV1
import fairshare.infrastructure.persistence.sqlite.events.protobuf.SettlementCurrencyChangedV1

internal object GroupEventCodec : EventCodec {
    private const val GROUP_CREATED = "group-created"
    private const val SETTLEMENT_CURRENCY_CHANGED = "settlement-currency-changed"
    private const val V1 = 1

    override fun encode(event: DomainEvent): EncodedEvent = when (event) {
        is GroupCreated -> encodeCreation(event)

        is SettlementCurrencyChanged -> EncodedEvent(
            SETTLEMENT_CURRENCY_CHANGED,
            V1,
            SettlementCurrencyChangedV1.newBuilder()
                .setSettlementCurrency(event.settlementCurrency.code)
                .build()
                .toByteArray(),
        )

        else -> throw IllegalArgumentException("Unsupported domain event")
    }

    override fun decode(event: EncodedEvent): DomainEvent = try {
        when (event.type to event.version) {
            GROUP_CREATED to V1 -> decodeCreation(event.payload)
            SETTLEMENT_CURRENCY_CHANGED to V1 -> decodeCurrencyChange(event.payload)
            else -> unsupportedFormat(event)
        }
    } catch (failure: InvalidProtocolBufferException) {
        // Parsing can attach a partially decoded payload; retain only the parser diagnostics.
        failure.setUnfinishedMessage(null)
        throw IllegalArgumentException("Malformed Protobuf event payload", failure)
    } catch (failure: InvalidInputException) {
        throw IllegalArgumentException(
            "Invalid recorded event value: ${failure.code.id}",
            redactedValidationCause(failure),
        )
    }

    private fun redactedValidationCause(failure: InvalidInputException): InvalidInputException =
        // Validation messages and nested causes can contain the raw rejected input.
        InvalidInputException(failure.code, failure.code.id).also { it.stackTrace = failure.stackTrace }

    private fun encodeCreation(event: GroupCreated): EncodedEvent {
        val displayName = event.displayName.value
        // Protobuf's Java writer otherwise replaces unpaired UTF-16 surrogates.
        require(Charsets.UTF_8.newEncoder().canEncode(displayName)) { "Display name cannot be encoded as UTF-8" }
        val payload = GroupCreatedV1.newBuilder()
            .setDisplayName(displayName)
            .setSettlementCurrency(event.settlementCurrency.code)
            .build()
        return EncodedEvent(GROUP_CREATED, V1, payload.toByteArray())
    }

    private fun decodeCreation(bytes: ByteArray): GroupCreated {
        val payload = GroupCreatedV1.parseFrom(bytes)
        require(payload.unknownFields.asMap().isEmpty()) { "Unknown group-created v1 fields" }
        val displayName = requiredField(payload.hasDisplayName(), payload.displayName, "group-created v1 display name")
        val settlementCurrency = requiredField(
            payload.hasSettlementCurrency(),
            payload.settlementCurrency,
            "group-created v1 Settlement currency",
        )
        return GroupCreated(GroupDisplayName.of(displayName), Currency.of(settlementCurrency))
    }

    private fun decodeCurrencyChange(bytes: ByteArray): SettlementCurrencyChanged {
        val payload = SettlementCurrencyChangedV1.parseFrom(bytes)
        require(payload.unknownFields.asMap().isEmpty()) { "Unknown settlement-currency-changed v1 fields" }
        val settlementCurrency = requiredField(
            payload.hasSettlementCurrency(),
            payload.settlementCurrency,
            "settlement-currency-changed v1 Settlement currency",
        )
        return SettlementCurrencyChanged(Currency.of(settlementCurrency))
    }

    private fun requiredField(present: Boolean, value: String?, name: String): String =
        requireNotNull(value.takeIf { present }) { "Missing $name" }

    private fun unsupportedFormat(event: EncodedEvent): Nothing =
        throw IllegalArgumentException("Unsupported event format ${event.type} v${event.version}")
}
