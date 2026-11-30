package fairshare.domain.groups

import fairshare.domain.events.ReplayException
import fairshare.domain.events.StreamRevision

/**
 * Indicates an invalid recorded Group transition, not a rejection of a business operation.
 *
 * @property groupId the Group whose history could not be replayed.
 */
public class GroupReplayException internal constructor(
    public val groupId: GroupId,
    sequence: Long,
    revision: StreamRevision,
    cause: Throwable,
) : ReplayException(
    sequence = sequence,
    revision = revision,
    message = "Invalid recorded Group transition: " +
        "groupId=${groupId.value}, " +
        "revision=${revision.value}, " +
        "sequence=$sequence",
    cause = cause,
)
