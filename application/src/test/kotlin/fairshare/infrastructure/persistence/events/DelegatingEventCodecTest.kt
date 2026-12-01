package fairshare.infrastructure.persistence.events

import fairshare.domain.events.DomainEvent
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class DelegatingEventCodecTest :
    BehaviorSpec({
        val first = FirstEvent()
        val second = SecondEvent()
        val firstCodec = StubEventTypeCodec("first", first)
        val secondCodec = StubEventTypeCodec("second", second)

        given("a registry with two independent event strategies") {
            val codec = DelegatingEventCodec(listOf(firstCodec, secondCodec))

            `when`("encoding registered events") {
                then("the concrete class selects its strategy") {
                    codec.encode(first).type shouldBe "first"
                    codec.encode(second).type shouldBe "second"
                }
            }

            `when`("decoding registered events") {
                then("the persisted identifier selects its strategy") {
                    codec.decode(EncodedEvent("first", 1, byteArrayOf())) shouldBe first
                    codec.decode(EncodedEvent("second", 2, byteArrayOf())) shouldBe second
                }
            }

            `when`("an inherited class or unknown identifier is supplied") {
                then("neither is eligible for dispatch") {
                    val unregistered = object : FirstEvent() {}
                    shouldThrow<IllegalArgumentException> { codec.encode(unregistered) }
                    shouldThrow<IllegalArgumentException> { codec.decode(EncodedEvent("unknown", 1, byteArrayOf())) }
                }
            }

            `when`("a registered strategy receives an unsupported version") {
                then("the strategy rejects the version") {
                    shouldThrow<IllegalArgumentException> {
                        codec.decode(EncodedEvent("second", 3, byteArrayOf()))
                    }.message shouldBe "second does not support v3"
                }
            }
        }

        given("a mutable list of strategies") {
            val strategies = mutableListOf(firstCodec, secondCodec)
            val codec = DelegatingEventCodec(strategies)

            `when`("the list is cleared after construction") {
                strategies.clear()

                then("the registry still dispatches the original registrations") {
                    codec.encode(first).type shouldBe "first"
                    codec.decode(EncodedEvent("second", 2, byteArrayOf())) shouldBe second
                }
            }
        }

        given("conflicting strategy registrations") {
            `when`("two strategies encode the same concrete class") {
                then("construction fails even when their persisted identifiers differ") {
                    shouldThrow<IllegalArgumentException> {
                        DelegatingEventCodec(listOf(firstCodec, StubEventTypeCodec("another-first", first)))
                    }.message shouldBe "Duplicate domain event codec registration"
                }
            }

            `when`("two strategies decode the same persisted identifier") {
                then("construction fails even when their concrete classes differ") {
                    shouldThrow<IllegalArgumentException> {
                        DelegatingEventCodec(listOf(firstCodec, StubEventTypeCodec("first", second)))
                    }.message shouldBe "Duplicate persisted event type registration"
                }
            }
        }
    })

private open class FirstEvent : DomainEvent

private class SecondEvent : DomainEvent

private class StubEventTypeCodec<E : DomainEvent>(override val eventType: String, private val event: E) :
    EventTypeCodec<E> {
    override val eventClass: Class<E> = event.javaClass
    private val currentVersion = if (eventType == "second") 2 else 1

    override fun encode(event: E): EncodedEvent = EncodedEvent(eventType, currentVersion, byteArrayOf())

    override fun decode(event: EncodedEvent): E {
        require(event.version in 1..currentVersion) { "$eventType does not support v${event.version}" }
        return this.event
    }
}
