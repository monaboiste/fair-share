package fairshare.application.groups

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe

class GroupRevisionTest :
    ExpectSpec({
        expect("zero cannot identify the revision of an existing Group") {
            shouldThrow<IllegalArgumentException> { GroupRevision(0) }
        }

        expect("a negative revision cannot identify the revision of an existing Group") {
            shouldThrow<IllegalArgumentException> { GroupRevision(-1) }
        }

        expect("Group revisions can use the full positive Long range") {
            GroupRevision(1).value shouldBe 1L
            GroupRevision(Long.MAX_VALUE).value shouldBe Long.MAX_VALUE
        }
    })
