package fairshare.domain.events

import java.util.Collections

/** A domain decision that either emits an ordered batch of facts or rejects the requested change. */
public sealed interface Decision<out E : DomainEvent, out Rejection> {
    /** An immutable batch of accepted events, which may be empty. */
    public class Accepted<out E : DomainEvent>(events: List<E>) : Decision<E, Nothing> {
        public val events: List<E> = Collections.unmodifiableList(events.toList())
    }

    /** An expected reason why the requested change was not accepted. */
    public data class Rejected<out Rejection>(val reason: Rejection) : Decision<Nothing, Rejection>
}
