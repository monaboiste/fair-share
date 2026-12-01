package fairshare.infrastructure.persistence.events

import fairshare.domain.events.DomainEvent

/** Dispatches events through a fixed set of per-type codecs. */
internal class DelegatingEventCodec(codecs: List<EventTypeCodec<*>>) : EventCodec {
    private val byClass = codecs.associateBy { it.eventClass }
    private val byType = codecs.associateBy { it.eventType }

    init {
        require(byClass.size == codecs.size) { "Duplicate domain event codec registration" }
        require(byType.size == codecs.size) { "Duplicate persisted event type registration" }
    }

    override fun encode(event: DomainEvent): EncodedEvent {
        val codec = requireNotNull(byClass[event.javaClass]) { "No codec registered for ${event.javaClass.name}" }
        return encodeWith(codec, event)
    }

    override fun decode(event: EncodedEvent): DomainEvent {
        val codec = requireNotNull(byType[event.type]) { "Unsupported event type ${event.type}" }
        return codec.decode(event)
    }

    private fun <E : DomainEvent> encodeWith(codec: EventTypeCodec<E>, event: DomainEvent): EncodedEvent =
        codec.encode(codec.eventClass.cast(event))
}
