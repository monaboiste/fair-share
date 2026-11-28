package fairshare.domain.groups

import java.util.UUID

/** Identifies a Group. An ID is not a credential. */
@JvmInline
public value class GroupId(public val value: UUID) {
    public companion object {
        /** Generates a new random Group identifier. */
        public fun random(): GroupId = GroupId(UUID.randomUUID())

        /** Returns the Group ID only if [text] is in canonical form. */
        public fun parse(text: String): GroupId? {
            val uuid = try {
                UUID.fromString(text)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return if (uuid.toString() == text) GroupId(uuid) else null
        }
    }
}
