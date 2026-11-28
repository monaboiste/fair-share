package fairshare.infrastructure.persistence.sqlite.events

/** The persisted event type and format version, with independently owned payload bytes. */
internal class EncodedEvent(val type: String, val version: Int, payload: ByteArray) {
    private val bytes = payload.clone()

    val payload: ByteArray get() = bytes.clone()
}
