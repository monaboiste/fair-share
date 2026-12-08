package fairshare.infrastructure.rest.groups

import fairshare.domain.events.StreamRevision
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe

class GroupTagCodecTest :
    ExpectSpec({
        expect("a positive revision round-trips through one stable strong g1 tag") {
            for (revision in listOf(StreamRevision(1), StreamRevision(Long.MAX_VALUE))) {
                val tag = GroupTagCodec.encode(revision)

                tag shouldBe "\"g1.${revision.value}\""
                GroupTagCodec.decode(tag) shouldBe revision
            }
        }

        expect("a stream that has not been created cannot provide a Group tag") {
            shouldThrow<IllegalArgumentException> { GroupTagCodec.encode(StreamRevision.INITIAL) }
        }

        expect("spaces and tabs around a tag do not affect its revision") {
            GroupTagCodec.decode(" \t\"g1.1\"\t ") shouldBe StreamRevision(1)
        }

        expect("only one standalone strong supported Group tag is recognized") {
            val tag = GroupTagCodec.encode(StreamRevision(1))
            val unsupportedTags = listOf(
                "",
                " ",
                "*",
                "W/$tag",
                "$tag, $tag",
                "\n$tag",
                "$tag\r",
            )

            unsupportedTags.forEach { GroupTagCodec.decode(it) shouldBe null }
        }

        expect("the revision must be canonical positive decimal within the application range") {
            val invalidRevisions = listOf("", "0", "01", "-1", "+1", "1.0", "١", "9223372036854775808")

            invalidRevisions.forEach { GroupTagCodec.decode("\"g1.$it\"") shouldBe null }
        }
    })
