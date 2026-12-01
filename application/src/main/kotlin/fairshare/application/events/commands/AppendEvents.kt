package fairshare.application.events.commands

import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision

/** Writes event batches with optimistic concurrency control. */
public fun interface AppendEvents {
    /**
     * Records a nonempty batch at the expected stream revision in the caller's write transaction.
     *
     * **Implementation requirements:**
     *
     * - Require and participate in the caller's writable transaction on the same data source; do not commit it.
     * - Preserve event order and metadata and advance the revision once per batch.
     * - Return [AppendResult.Appended] provisionally; only the caller can confirm the enclosing commit.
     * - Write nothing on revision mismatch.
     * - Propagate technical failures and never retry.
     *
     * @throws IllegalArgumentException if [events] is empty.
     */
    public fun append(streamId: StreamId, expectedRevision: StreamRevision, events: List<PendingEvent>): AppendResult
}
