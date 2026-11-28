package fairshare.application.queries.groups

import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupResult
import fairshare.application.groups.rejectAmbientTransaction
import fairshare.application.queries.ports.LoadGroupView
import fairshare.domain.groups.GroupId

/** Returns one fresh committed Group view without loading its event history. */
public class GetGroup(private val loadGroupView: LoadGroupView) {
    /**
     * Returns the addressed view and its checked revision. Propagates persistence and consistency failures unchanged.
     *
     * @throws GroupNotFoundException if the Group is absent.
     * @throws IllegalStateException if called within an ambient transaction.
     */
    public operator fun invoke(groupId: GroupId): GroupResult {
        rejectAmbientTransaction()
        return loadGroupView.load(groupId) ?: throw GroupNotFoundException(groupId)
    }
}
