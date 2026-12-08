# Stateful event-sourced aggregates with explicit reconstruction

## Aggregate state and events

Use the abstract `AggregateRoot<Id, E : DomainEvent>` base class with an immutable ID and base `StreamRevision`. An
aggregate's state is mutable but encapsulated. `Group` has a private constructor and exposes no public setters or
unrestricted copying. `Group.establish()` takes typed domain values, not a command or an existing event, and raises
`GroupEstablished`. Domain operations validate current business rules and generate events containing immutable values,
not aggregate references.

`raiseEvent()` first applies a new event using the protected `applyEvent()`, then records it in the single private,
ordered collection of pending events. `applyEvent()` validates a recorded transition before changing state and never
registers pending events. A failed application does not record an event. Business operations return `Unit` when no
result is needed, and expected business rule violations use semantic, typed domain exceptions instead of returning a
decision or generic result. Invalid domain values and invalid history are distinct from business rejections and from
application or infrastructure failures.

> An aggregate does not increment its revision when raising domain events. The revision represents the last confirmed
> committed revision known to the aggregate, not its current in-memory state. A revision advances once per committed
> non-empty event batch, regardless of the number of events in that batch.

## Lifecycle

An aggregate instance belongs to one application use case and is neither shared nor cached. Application creates or
rehydrates it, executes business operations, and calls `drainPendingEvents()` to take an independent, ordered snapshot
and clear the pending collection. It performs no further business operations on that instance. Application supplies
event IDs and a shared recording timestamp for the batch before the write transaction. Persistence assigns stream
sequences and the committed batch revision. Domain does not generate metadata, own transactions, or persist events.

> Draining pending events transfers ownership of newly raised domain events to application. It does not acknowledge
> persistence or commit, and it does not change the aggregate revision. The aggregate instance is discarded after the
> use case, regardless of the transaction outcome.

There is no commit acknowledgement method. Do not restore drained events or retry using the same instance after failure.
Setting the same Settlement currency is a no-op, even if changing it would be prohibited. See
[ADR 0005](0005-group-revision-etags-and-no-op-writes.md) for no-op and HTTP semantics.

## Explicit reconstruction

`Group.rehydrate()` takes the Group ID, the stream's committed revision, and its ordered Group events. It requires a
noninitial revision and a nonempty history that starts with exactly one `GroupEstablished` event. It replays through
`applyEvent()` without generating pending events or metadata and rejects impossible transitions without returning
partial state. Replay validates historical facts independently of current business rules: it does not invoke business
operations, run Pricing, or recalculate financial facts.

Application handles a missing stream as Group not found for existing-Group writes. Rely on `LoadEvents` to return the
requested stream and on `EventStream` for structural validation; do not repeat the stream identity check at the use-case
boundary. Map the ordered event envelopes to Group facts using a checked Kotlin cast to `GroupEvent`. A foreign event is
invalid history and the failed cast aborts reconstruction. No separate type check or exception translation is required
in application. Let replay and cast failures propagate to the existing internal error handling and server logs; do not
wrap them solely to add envelope metadata. Domain replay failures retain the offending event's one-based position and
original cause. Keep diagnostics out of public responses. The offline rebuild uses the same reconstruction contract;
`GetGroup` reads the derived view without reconstruction, as specified in
[ADR 0004](0004-synchronous-group-views-with-offline-rebuild.md).

Decision: [Event-sourced aggregate design](https://github.com/monaboiste/fair-share/issues/28).
