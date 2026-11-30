package fairshare.domain.groups

/**
 * Indicates an invalid recorded Group transition, not a rejection of a business operation.
 *
 * @property sequence the one-based position of the offending event in the supplied history.
 */
public class GroupReplayException internal constructor(public val sequence: Long, cause: IllegalArgumentException) :
    IllegalStateException("Invalid recorded Group transition at sequence $sequence", cause)
