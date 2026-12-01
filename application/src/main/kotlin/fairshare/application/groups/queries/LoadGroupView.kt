package fairshare.application.groups.queries

import fairshare.application.groups.GroupResult
import fairshare.domain.groups.GroupId

/** Reads committed Group views without replaying events. */
public fun interface LoadGroupView {
    /**
     * Returns a fresh committed view and its revision, or `null` if neither view nor stream exists.
     *
     * **Implementation requirements:**
     *
     * - Reject ambient transactions.
     * - Read the view and check for its stream and matching revision in one committed snapshot.
     * - Treat missing counterparts and unequal revisions as technical failures, not absence.
     * - Do not load or validate event payloads.
     */
    public fun load(groupId: GroupId): GroupResult?
}
