package fairshare.domain.groups

import fairshare.domain.events.DomainEvent
import fairshare.domain.money.Currency

/** A recorded fact about a Group. */
public sealed interface GroupEvent : DomainEvent

/** The name and initial Settlement currency of a newly created Group. */
public data class GroupCreated(val displayName: GroupDisplayName, val settlementCurrency: Currency) : GroupEvent

/** The new Settlement currency of an existing Group. */
public data class SettlementCurrencyChanged(val settlementCurrency: Currency) : GroupEvent
