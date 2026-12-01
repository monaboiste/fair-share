package fairshare.domain.groups

import fairshare.domain.events.AggregateRoot
import fairshare.domain.events.StreamRevision
import fairshare.domain.money.Currency

/** A named Group with its own Settlement currency, whose state changes only by applying domain events. */
public class Group private constructor(id: GroupId, revision: StreamRevision) :
    AggregateRoot<GroupId, GroupEvent>(id, revision) {

    private var _displayName: DisplayName? = null
    private var _settlementCurrency: Currency? = null

    /** The Group's display name. */
    public val displayName: DisplayName
        get() = checkNotNull(_displayName) {
            "Group ${id.value} has no initialized display name"
        }

    /** The Group's current Settlement currency. */
    public val settlementCurrency: Currency
        get() = checkNotNull(_settlementCurrency) {
            "Group ${id.value} has no initialized settlement currency"
        }

    /** Changes the Settlement currency and raises a fact unless the currency is already set to [currency]. */
    public fun changeSettlementCurrency(currency: Currency) {
        if (settlementCurrency == currency) {
            return
        }

        raiseEvent(SettlementCurrencyChanged(currency))
    }

    override fun applyEvent(event: GroupEvent) {
        when (event) {
            is GroupEstablished -> applyGroupEstablished(event)
            is SettlementCurrencyChanged -> applySettlementCurrencyChanged(event)
        }
    }

    private fun applyGroupEstablished(event: GroupEstablished) {
        _displayName = event.displayName
        _settlementCurrency = event.settlementCurrency
    }

    private fun applySettlementCurrencyChanged(event: SettlementCurrencyChanged) {
        require(_settlementCurrency != event.settlementCurrency) {
            "A currency change must change the currency"
        }

        _settlementCurrency = event.settlementCurrency
    }

    public companion object {
        /** Establishes a Group and raises [GroupEstablished]. */
        public fun establish(id: GroupId, displayName: DisplayName, settlementCurrency: Currency): Group =
            Group(id, StreamRevision.INITIAL).apply {
                raiseEvent(GroupEstablished(displayName, settlementCurrency))
            }

        /**
         * Reconstructs a Group from its complete, ordered history at the supplied committed [revision].
         * The history must begin with [GroupEstablished] and contain no other establishment event.
         * Replay raises no pending events and validates recorded facts, not current business rules.
         *
         * @throws IllegalArgumentException if the revision is initial or [events] is empty.
         * @throws GroupReplayException if a recorded transition is invalid.
         */
        public fun rehydrate(id: GroupId, revision: StreamRevision, events: List<GroupEvent>): Group {
            require(revision != StreamRevision.INITIAL) {
                "An existing Group must have a committed revision"
            }
            require(events.isNotEmpty()) {
                "Group history must contain events"
            }

            val group = Group(id, revision)

            events.forEachIndexed { index, event ->
                try {
                    if (index == 0) {
                        require(event is GroupEstablished) {
                            "Complete Group history must start with GroupEstablished"
                        }
                    } else {
                        require(event !is GroupEstablished) {
                            "A Group cannot be established twice"
                        }
                    }

                    group.applyEvent(event)
                } catch (failure: IllegalArgumentException) {
                    throw GroupReplayException(
                        group.id,
                        index + 1L,
                        group.revision,
                        failure,
                    )
                }
            }

            return group
        }
    }
}
