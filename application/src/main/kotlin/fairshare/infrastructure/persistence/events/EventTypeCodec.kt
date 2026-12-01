package fairshare.infrastructure.persistence.events

import fairshare.domain.events.DomainEvent

/** Serializes one concrete domain event type. */
internal interface EventTypeCodec<E : DomainEvent> {
    /**
     * **Implementation requirements:**
     *
     * - Use the concrete domain event class as the encoding key.
     * - Keep class and type identifiers fixed for the lifetime of the strategy.
     * - Use an explicit persisted identifier independent of class names.
     */
    val eventClass: Class<E>

    /** The stable persistence identifier for this event type. */
    val eventType: String

    /** Writes the current payload version without accessing the database. */
    fun encode(event: E): EncodedEvent

    /**
     * Reads all supported versions of this event type without accessing the database.
     *
     * @throws IllegalArgumentException for another event type, an unsupported version, or a malformed payload.
     */
    fun decode(event: EncodedEvent): E
}
