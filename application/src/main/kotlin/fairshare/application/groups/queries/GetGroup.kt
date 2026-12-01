package fairshare.application.groups.queries

import fairshare.application.groups.GroupNotFoundException
import fairshare.domain.groups.GroupId

/** Returns one fresh committed Group view without loading its event history. */
internal class GetGroup(private val loadGroupView: LoadGroupView) {
    /**
     * Returns the addressed view and its checked revision. Propagates persistence and consistency failures unchanged.
     *
     * @throws GroupNotFoundException if the Group is absent.
     * @throws IllegalStateException if called within an ambient transaction.
     */
    internal operator fun invoke(groupId: GroupId): GroupView =
        loadGroupView.load(groupId) ?: throw GroupNotFoundException(groupId)
}
