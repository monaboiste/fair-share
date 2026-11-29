package fairshare.domain.groups

import java.util.UUID

/** Identifies a Group by its canonical UUID text. An ID is not a credential. */
@JvmInline
public value class GroupId(public val value: String) {
    init {
        require(UUID.fromString(value).toString() == value) { "Group ID must be a canonical UUID" }
    }

    public companion object {
        /** Generates a new random Group identifier. */
        public fun random(): GroupId = GroupId(UUID.randomUUID().toString())
    }
}
