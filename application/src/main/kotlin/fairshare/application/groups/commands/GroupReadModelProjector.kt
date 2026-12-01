package fairshare.application.groups.commands

import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId

/**
 * Applies recorded Group facts to the read model. The live write path supports only a single establishment event.
 */
public fun interface GroupReadModelProjector {
    /**
     * Projects the nonempty, ordered [events] just appended for [groupId] at their assigned positive stream [revision].
     *
     * **Implementation requirements:**
     *
     * - Require and participate in the caller's existing writable transaction on the same data source as the append.
     *   Do not open, commit, suspend, or retry the transaction.
     * - Apply events in order and leave the view at the assigned batch revision.
     * - Interpret recorded facts without re-running command rules or modifying event history.
     * - Fail on unsupported batches or inconsistent projection state; propagate failures so the caller can roll back.
     */
    public fun project(groupId: GroupId, revision: StreamRevision, events: List<GroupEvent>)
}
