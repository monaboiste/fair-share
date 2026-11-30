package fairshare.domain.events

/**
 * A stateful event-sourced aggregate for a single application use case.
 *
 * **Implementation requirements:**
 *
 * - Provide explicit creation and rehydration entry points.
 * - Never expose partially initialized aggregate instances.
 * - Rehydration must not raise pending events.
 * - Validate historical facts independently of current business rules.
 * - Reject invalid historical transitions with an aggregate-specific [ReplayException],
 *   preserving the offending event sequence and original cause.
 *
 * @property id the immutable aggregate identity.
 * @property revision the last confirmed committed stream revision known to this instance.
 */
public abstract class AggregateRoot<Id, E : DomainEvent>(public val id: Id, public val revision: StreamRevision) {
    private val pendingEvents = mutableListOf<E>()

    /**
     * Transfers an independent snapshot of the pending events, in order, and clears the internal collection.
     * Does not persist events, acknowledge a commit, or change [revision].
     *
     * The caller must not execute further business operations on this instance after draining its events.
     */
    public fun drainPendingEvents(): List<E> {
        val events = pendingEvents.toList()
        pendingEvents.clear()
        return events
    }

    /** Applies a newly raised event and records it for persistence only if application succeeds. */
    protected fun raiseEvent(event: E) {
        applyEvent(event)
        pendingEvents.add(event)
    }

    /**
     * Applies a domain event without recording it as newly raised.
     *
     * **Implementation requirements:**
     *
     * - Validate the recorded transition before modifying state.
     * - Do not raise or register pending events or invoke current business operations.
     */
    protected abstract fun applyEvent(event: E)
}
