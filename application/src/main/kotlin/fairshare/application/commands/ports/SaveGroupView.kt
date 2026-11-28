package fairshare.application.commands.ports

import fairshare.application.groups.GroupResult

/** Persists the synchronous Group view derived from an event batch. */
public fun interface SaveGroupView {
    /**
     * Stores the complete view at the revision assigned by the append.
     *
     * **Implementation requirements:**
     *
     * - Participate in the caller's writable transaction on the same data source as the append.
     * - Replace all previous view data for the Group; never commit or retry independently.
     * - Propagate technical failures.
     */
    public fun save(result: GroupResult)
}
