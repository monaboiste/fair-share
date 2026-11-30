package fairshare.domain.events

/**
 * Base type for invalid recorded transitions encountered during rehydration. Subclasses add aggregate-specific context.
 *
 * @property sequence the one-based position of the offending event.
 * @property revision the committed revision of the stream being replayed, not the offending event's batch revision.
 */
public open class ReplayException protected constructor(
    public val sequence: Long,
    public val revision: StreamRevision,
    message: String,
    cause: Throwable,
) : IllegalStateException(message, cause)
