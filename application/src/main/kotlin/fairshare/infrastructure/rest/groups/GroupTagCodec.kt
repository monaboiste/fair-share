package fairshare.infrastructure.rest.groups

import fairshare.domain.events.StreamRevision

internal object GroupTagCodec {
    private const val VERSION = "g1"
    private val format = Regex("\"$VERSION\\.([1-9][0-9]*)\"")

    fun encode(revision: StreamRevision): String {
        require(revision != StreamRevision.INITIAL)
        return "\"$VERSION.${revision.value}\""
    }

    fun decode(tag: String): StreamRevision? = format.matchEntire(tag.trim(' ', '\t'))
        ?.groupValues?.get(1)
        ?.toLongOrNull()
        ?.let(::StreamRevision)
}
