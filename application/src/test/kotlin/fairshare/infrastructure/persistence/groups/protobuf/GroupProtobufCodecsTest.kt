package fairshare.infrastructure.persistence.groups.protobuf

import com.google.protobuf.InvalidProtocolBufferException
import fairshare.domain.events.DomainEvent
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import fairshare.infrastructure.persistence.events.DelegatingEventCodec
import fairshare.infrastructure.persistence.events.EncodedEvent
import fairshare.infrastructure.persistence.events.EventCodec
import fairshare.infrastructure.persistence.events.EventCodecConfiguration
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.springframework.context.annotation.AnnotationConfigApplicationContext

class GroupProtobufCodecsTest :
    ExpectSpec({
        val established = GroupEstablished(DisplayName("  Café crew ☕  "), Currency.of("EUR"))
        val changed = SettlementCurrencyChanged(Currency.of("CHF"))

        expect("the configured event codec decodes both historical v1 fixtures") {
            AnnotationConfigApplicationContext(
                EventCodecConfiguration::class.java,
                GroupEventCodecConfiguration::class.java,
            ).use { context ->
                val codec = context.getBean(EventCodec::class.java)
                codec.decode(EncodedEvent("group-established", 1, protobufFixture("group-established-v1"))) shouldBe
                    established
                codec.decode(
                    EncodedEvent("settlement-currency-changed", 1, protobufFixture("settlement-currency-changed-v1")),
                ) shouldBe changed
            }
        }

        mapOf("group-established" to established, "settlement-currency-changed" to changed).forEach { (type, event) ->
            expect("the current $type writer uses its stable identifier and version and round-trips domain data") {
                val encoded = groupEventCodec.encode(event)
                encoded.type shouldBe type
                encoded.version shouldBe 1
                groupEventCodec.decode(encoded) shouldBe event
            }
        }

        expect("a display name containing a supplementary Unicode character round-trips unchanged") {
            val event = GroupEstablished(DisplayName("  🚀 crew  "), Currency.of("EUR"))
            groupEventCodec.decode(groupEventCodec.encode(event)) shouldBe event
        }

        expect("encoding refuses an unpaired UTF-16 surrogate instead of changing the display name") {
            val event = GroupEstablished(DisplayName("crew \uD800"), Currency.of("EUR"))
            shouldThrow<IllegalArgumentException> { groupEventCodec.encode(event) }
        }

        expect("an unrecognized domain event cannot be encoded") {
            shouldThrow<IllegalArgumentException> { groupEventCodec.encode(object : DomainEvent {}) }
        }

        listOf(
            Triple("group-established", 0, "group-established-v1"),
            Triple("group-established", 2, "group-established-v1"),
            Triple("settlement-currency-changed", 2, "settlement-currency-changed-v1"),
            Triple("unknown", 1, "group-established-v1"),
            Triple("group-created", 1, "group-established-v1"),
        ).forEach { (type, version, fixture) ->
            expect("dispatch rejects $type v$version even when its bytes describe a supported event") {
                val failure = shouldThrow<IllegalArgumentException> {
                    groupEventCodec.decode(EncodedEvent(type, version, protobufFixture(fixture)))
                }
                val expected = when (type) {
                    "group-established", "settlement-currency-changed" -> "Unsupported event format $type v$version"
                    else -> "Unsupported event type $type"
                }
                failure.message shouldBe expected
            }
        }

        expect("a typed strategy rejects a different persisted type even when its payload is valid") {
            val bytes = protobufFixture("group-established-v1")
            shouldThrow<IllegalArgumentException> {
                ProtoGroupEstablishedCodec.decode(EncodedEvent("settlement-currency-changed", 1, bytes))
            }.message shouldBe "Unsupported event type settlement-currency-changed"
        }

        val structuralFailures = listOf(
            Triple(
                "group-established",
                "0a014112034555521801",
                "Unknown fields in fairshare.persistence.groups.GroupEstablishedV1",
            ),
            Triple("group-established", "1203455552", "Missing group-established v1 display name"),
            Triple("group-established", "0a0141", "Missing group-established v1 Settlement currency"),
            Triple(
                "settlement-currency-changed",
                "0a034348461001",
                "Unknown fields in fairshare.persistence.groups.SettlementCurrencyChangedV1",
            ),
            Triple("settlement-currency-changed", "", "Missing settlement-currency-changed v1 Settlement currency"),
        )
        structuralFailures.forEach { (type, hex, reason) ->
            expect(reason) {
                val failure = decodeFailure(type, hex.hexToByteArray())
                failure.message shouldBe reason
                failure.cause shouldBe null
            }
        }

        listOf("empty" to "0a001203455552", "whitespace-only" to "0a0220201203455552").forEach { (description, hex) ->
            expect("a present $description display name fails recorded-value validation, not presence validation") {
                val failure = decodeFailure("group-established", hex.hexToByteArray())
                failure.cause.shouldBeInstanceOf<InvalidInputException>().code shouldBe
                    ValidationErrorCode.BLANK_DISPLAY_NAME
            }
        }

        val invalidCurrencies = mapOf("empty" to "", "lowercase" to "eur", "pseudo-currency" to "XXX")
        invalidCurrencies.forEach { (description, code) ->
            expect("both v1 formats reject a present $description Settlement currency as an invalid value") {
                val value = byteArrayOf(code.length.toByte()) + code.encodeToByteArray()
                val establishment = decodeFailure("group-established", "0a014112".hexToByteArray() + value)
                val change = decodeFailure("settlement-currency-changed", byteArrayOf(0x0a) + value)

                for (failure in listOf(establishment, change)) {
                    failure.cause.shouldBeInstanceOf<InvalidInputException>().code shouldBe
                        ValidationErrorCode.UNSUPPORTED_CURRENCY
                }
            }
        }

        expect("an invalid currency preserves its validation reason without exposing the rejected input") {
            val secret = "not-a-currency"
            val bytes = byteArrayOf(0x0a, secret.length.toByte()) + secret.encodeToByteArray()
            val failure = decodeFailure("settlement-currency-changed", bytes)
            val cause = failure.cause.shouldBeInstanceOf<InvalidInputException>()

            cause.code shouldBe ValidationErrorCode.UNSUPPORTED_CURRENCY
            cause.cause shouldBe null
            failure.stackTraceToString() shouldNotContain secret
        }

        expect("a truncated field retains the parser failure but never makes partially decoded values available") {
            val secret = "private display name"
            val bytes =
                byteArrayOf(0x0a, secret.length.toByte()) + secret.encodeToByteArray() + "120345".hexToByteArray()
            val failure = decodeFailure("group-established", bytes)

            failure.message shouldBe "Malformed Protobuf event payload"
            failure.cause.shouldBeInstanceOf<InvalidProtocolBufferException>().unfinishedMessage shouldBe null
            failure.stackTraceToString() shouldNotContain secret
        }

        val malformedPayloads = listOf(
            Triple("group-established", "0a01ff1203455552", "invalid UTF-8"),
            Triple("settlement-currency-changed", "0a0343", "a truncated field"),
        )
        malformedPayloads.forEach { (type, hex, description) ->
            expect("$type rejects $description as malformed Protobuf") {
                val failure = decodeFailure(type, hex.hexToByteArray())
                failure.cause.shouldBeInstanceOf<InvalidProtocolBufferException>()
            }
        }

        expect("repeated group-established v1 scalar fields use the last value of each field") {
            val historical = protobufFixture("group-established-v1")
            val bytes = "0a001200".hexToByteArray() + historical
            groupEventCodec.decode(EncodedEvent("group-established", 1, bytes)) shouldBe established
        }

        expect("repeated settlement-currency-changed v1 scalars use the last value") {
            val bytes = "0a00".hexToByteArray() + protobufFixture("settlement-currency-changed-v1")
            groupEventCodec.decode(EncodedEvent("settlement-currency-changed", 1, bytes)) shouldBe changed
        }

        expect("a valid first value cannot mask an invalid final value in a repeated scalar field") {
            val bytes = protobufFixture("settlement-currency-changed-v1") + "0a00".hexToByteArray()
            val failure = decodeFailure("settlement-currency-changed", bytes)
            failure.cause.shouldBeInstanceOf<InvalidInputException>().code shouldBe
                ValidationErrorCode.UNSUPPORTED_CURRENCY
        }
    })

private fun decodeFailure(type: String, bytes: ByteArray): IllegalArgumentException = shouldThrow {
    groupEventCodec.decode(EncodedEvent(type, 1, bytes))
}

internal val groupEventCodec: EventCodec =
    DelegatingEventCodec(listOf(ProtoGroupEstablishedCodec, ProtoSettlementCurrencyChangedCodec))

internal fun protobufFixture(name: String): ByteArray =
    checkNotNull(GroupProtobufCodecsTest::class.java.getResourceAsStream("/events/protobuf/$name.pb")).use {
        it.readBytes()
    }
