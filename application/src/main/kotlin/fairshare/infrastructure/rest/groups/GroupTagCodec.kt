package fairshare.infrastructure.rest.groups

import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupId
import kotlin.io.encoding.Base64

internal data class GroupTag(val groupId: GroupId, val revision: StreamRevision)

/** Group-scoped strong validator. Change the version if representation data would otherwise reuse a tag. */
internal object GroupTagCodec {
    private const val VERSION = "g2"
    private val format = Regex("\"$VERSION\\.([A-Za-z0-9_-]+)\\.([1-9][0-9]*)\"")
    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    fun encode(groupId: GroupId, revision: StreamRevision): String {
        require(revision != StreamRevision.INITIAL) { "Group ETag requires an existing stream" }
        return "\"$VERSION.${encodeGroupId(groupId)}.${revision.value}\""
    }

    /** Decodes one canonical strong Group tag, or returns null if it is malformed or unsupported. */
    fun decode(tag: String): GroupTag? = format.matchEntire(tag)?.let { match ->
        val (encodedId, revisionText) = match.destructured
        val revision = revisionText.toLongOrNull()
        val groupId = decodeGroupId(encodedId)
        if (groupId == null || revision == null) null else GroupTag(groupId, StreamRevision(revision))
    }

    private fun encodeGroupId(groupId: GroupId): String = base64.encode(groupId.value.encodeToByteArray())

    private fun decodeGroupId(encodedId: String): GroupId? {
        val groupId = try {
            GroupId(base64.decode(encodedId).decodeToString())
        } catch (_: IllegalArgumentException) {
            return null
        }
        return groupId.takeIf { encodeGroupId(it) == encodedId }
    }
}
