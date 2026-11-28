package fairshare.domain.groups

import fairshare.domain.events.AggregateRoot
import fairshare.domain.events.Decision
import fairshare.domain.money.Currency

/** The immutable state of a named Group with its own Settlement currency. */
public class Group private constructor(
    override val id: GroupId,
    public val displayName: GroupDisplayName,
    public val settlementCurrency: Currency,
) : AggregateRoot<GroupId, GroupEvent, Group> {
    /** Applies a recorded fact, rejecting an impossible transition. */
    override fun evolve(event: GroupEvent): Group = when (event) {
        is GroupCreated -> throw IllegalArgumentException("A Group cannot be created twice")

        is SettlementCurrencyChanged -> {
            require(settlementCurrency != event.settlementCurrency) { "A currency change must change the currency" }
            Group(id, displayName, event.settlementCurrency)
        }
    }

    public companion object {
        /** Decides creation from already validated inputs without constructing or mutating a Group. */
        public fun decideCreation(
            displayName: GroupDisplayName,
            settlementCurrency: Currency,
        ): Decision.Accepted<GroupCreated> = Decision.Accepted(listOf(GroupCreated(displayName, settlementCurrency)))

        /** Constructs a Group from its recorded creation fact. */
        public fun from(id: GroupId, event: GroupCreated): Group =
            Group(id, event.displayName, event.settlementCurrency)
    }
}
