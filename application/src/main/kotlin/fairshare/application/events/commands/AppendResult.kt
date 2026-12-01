package fairshare.application.events.commands

import fairshare.domain.events.StreamRevision

/** Outcomes of a conditional append inside an uncommitted transaction. */
public sealed interface AppendResult {
    /** The batch was written at [revision]; this does not acknowledge a commit. */
    public data class Appended(public val revision: StreamRevision) : AppendResult {
        init {
            require(revision != StreamRevision.INITIAL) { "Appended revision must be positive" }
        }
    }

    /** The expected revision did not match and no events were written by this attempt. */
    public data object RevisionMismatch : AppendResult
}
