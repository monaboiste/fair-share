package fairshare.domain.groups

import fairshare.domain.events.AggregateRoot
import fairshare.domain.money.Currency

/** The immutable state of a named Group with its own Settlement currency. */
public class Group private constructor(
    override val id: GroupId,
    public val displayName: DisplayName,
    public val settlementCurrency: Currency,
) : AggregateRoot<GroupId, GroupEvent, Group> {
    /** Constructs a Group from its recorded creation fact. */
    public constructor(id: GroupId, event: GroupCreated) : this(
        id = id,
        displayName = event.displayName,
        settlementCurrency = event.settlementCurrency,
    )

    /** Applies a recorded fact, rejecting an impossible transition. */
    override fun evolve(event: GroupEvent): Group = when (event) {
        is GroupCreated -> throw IllegalArgumentException("A Group cannot be created twice")

        is SettlementCurrencyChanged -> {
            require(settlementCurrency != event.settlementCurrency) { "A currency change must change the currency" }
            Group(id, displayName, event.settlementCurrency)
        }
    }
}
