package fairshare.application.commands.groups

import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupView
import fairshare.application.groups.rejectAmbientTransaction
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.Group
import fairshare.domain.groups.GroupCreated
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/** The caller's validated inputs for a new Group. */
public data class CreateGroupCommand(val displayName: DisplayName, val settlementCurrency: Currency)

/** Creates a Group and returns its initial committed view and revision. */
public class CreateGroup(
    appendEvents: AppendEvents,
    saveGroupView: SaveGroupView,
    transactions: TransactionTemplate,
    private val clock: Clock,
    private val newGroupId: () -> GroupId,
    private val newEventId: () -> EventId,
) {
    private val writer = GroupWriter(appendEvents, saveGroupView, transactions)

    /**
     * Makes one conditional append without loading or retrying. A generated ID collision is an internal failure
     * after confirmed non-commit. Technical failures propagate unchanged and need not imply rollback.
     *
     * @throws IllegalStateException if called within an ambient transaction.
     */
    public operator fun invoke(command: CreateGroupCommand): GroupResult {
        rejectAmbientTransaction()
        val id = newGroupId()
        val event = GroupCreated(command.displayName, command.settlementCurrency)
        val group = Group.from(id, event)
        val view = GroupView(group.id, group.displayName, group.settlementCurrency)
        val batch = listOf(PendingEvent(newEventId(), clock.instant(), event))
        return writer.write(view, StreamRevision.INITIAL, batch) ?: throw GroupIdCollisionException(id)
    }
}
