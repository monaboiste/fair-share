package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupRevision
import fairshare.domain.groups.GroupId
import kotlin.io.encoding.Base64

internal data class GroupTag(val groupId: GroupId, val revision: GroupRevision)

/** Group-scoped strong validator. Change the version if representation data would otherwise reuse a tag. */
internal object GroupTagCodec {
    private const val VERSION = "g1"
    private val format = Regex("\"$VERSION\\.([A-Za-z0-9_-]+)\\.([1-9][0-9]*)\"")
    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    fun encode(groupId: GroupId, revision: GroupRevision): String =
        "\"$VERSION.${encodeGroupId(groupId)}.${revision.value}\""

    /** Decodes one canonical strong Group tag, or returns null if it is malformed or unsupported. */
    fun decode(tag: String): GroupTag? = format.matchEntire(tag)?.let { match ->
        val (encodedId, revisionText) = match.destructured
        val revision = revisionText.toLongOrNull()
        val groupId = decodeGroupId(encodedId)
        if (groupId == null || revision == null) null else GroupTag(groupId, GroupRevision(revision))
    }

    private fun encodeGroupId(groupId: GroupId): String = base64.encode("${groupId.value}".encodeToByteArray())

    private fun decodeGroupId(encodedId: String): GroupId? {
        val bytes = try {
            base64.decode(encodedId)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return GroupId.parse(bytes.decodeToString())
            ?.takeIf { encodeGroupId(it) == encodedId }
    }
}
