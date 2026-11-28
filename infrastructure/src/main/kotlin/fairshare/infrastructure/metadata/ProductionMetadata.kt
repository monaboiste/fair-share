package fairshare.infrastructure.metadata

import fairshare.domain.events.EventId
import fairshare.domain.groups.GroupId
import java.time.Clock

/** The system clock in UTC, used for recording times and UTC dates. */
public val utcClock: Clock = Clock.systemUTC()

/** Generates a random Group identity. */
public val randomGroupId: () -> GroupId = GroupId::random

/** Generates a random event identity. */
public val randomEventId: () -> EventId = EventId::random
