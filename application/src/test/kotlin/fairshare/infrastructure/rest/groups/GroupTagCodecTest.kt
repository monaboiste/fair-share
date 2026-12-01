package fairshare.infrastructure.rest.groups

import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import java.util.Base64

class GroupTagCodecTest :
    ExpectSpec({
        val canonicalId = "12345678-9abc-def0-1234-56789abcdef0"
        val groupId = GroupId(canonicalId)
        val encodedId = base64Url(canonicalId)

        expect("each Group and positive revision round-trip through one stable strong tag") {
            for (revision in listOf(StreamRevision(1), StreamRevision(Long.MAX_VALUE))) {
                val tag = GroupTagCodec.encode(groupId, revision)

                tag shouldBe "\"g2.$encodedId.${revision.value}\""
                val decoded = checkNotNull(GroupTagCodec.decode(tag))
                decoded.groupId shouldBe groupId
                decoded.revision.value shouldBe revision.value
            }
        }

        expect("different Groups never share a tag for the same revision") {
            val otherGroup = GroupId("12345678-9abc-def0-1234-56789abcdef1")
            val revision = StreamRevision(1)

            (GroupTagCodec.encode(groupId, revision) == GroupTagCodec.encode(otherGroup, revision)) shouldBe false
        }

        expect("a stream that has not been created cannot provide a Group tag") {
            shouldThrow<IllegalArgumentException> { GroupTagCodec.encode(groupId, StreamRevision.INITIAL) }
        }

        expect("only one standalone strong supported Group tag is recognized") {
            val tag = GroupTagCodec.encode(groupId, StreamRevision(1))
            val unsupportedTags = listOf(
                "",
                " ",
                "*",
                "W/$tag",
                "$tag, $tag",
                " $tag",
                "$tag ",
                "\"g1.$encodedId.1\"",
                "\"g3.$encodedId.1\"",
            )

            unsupportedTags.forEach { GroupTagCodec.decode(it) shouldBe null }
        }

        expect("the Group identifier must use canonical unpadded base64url of a canonical identifier") {
            val invalidIds = listOf(
                "$encodedId=",
                "!",
                "A",
                "_w",
                base64Url("not an identifier"),
                base64Url("12345678-9ABC-DEF0-1234-56789ABCDEF0"),
                base64Url("1-2-3-4-5"),
            )

            invalidIds.forEach { GroupTagCodec.decode("\"g2.$it.1\"") shouldBe null }
        }

        expect("the revision must be canonical positive decimal within the application range") {
            val invalidRevisions = listOf("", "0", "01", "-1", "+1", "1.0", "١", "9223372036854775808")

            invalidRevisions.forEach { GroupTagCodec.decode("\"g2.$encodedId.$it\"") shouldBe null }
        }
    })

private fun base64Url(value: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
