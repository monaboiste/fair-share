package fairshare.domain.events

/** An identified state with deterministic evolution from recorded facts. */
public interface AggregateRoot<Id, in E : DomainEvent, out State> {
    public val id: Id

    /**
     * Applies a recorded event without modifying the receiver or emitting new facts.
     *
     * **Implementation requirements:** Reject impossible recorded transitions without returning partial state.
     */
    public fun evolve(event: E): State
}
