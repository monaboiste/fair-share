package fairshare.domain.groups

import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe

class GroupValuesTest :
    ExpectSpec({
        expect("Group IDs have exactly one canonical spelling") {
            val canonical = "abcdef00-0000-0000-0000-000000000001"
            GroupId(canonical).value shouldBe canonical
            listOf(canonical.uppercase(), "1-0-0-0-1", "not-an-id", " $canonical").forEach {
                shouldThrow<IllegalArgumentException> { GroupId(it) }
            }
        }

        expect("blank names are rejected with the intrinsic field code") {
            shouldThrow<InvalidInputException> { DisplayName(" \t\n") }.code shouldBe
                ValidationErrorCode.BLANK_DISPLAY_NAME
        }

        expect("a display name cannot contain an unpaired surrogate") {
            for (name in listOf("Trip \uD800", "Trip \uDC00")) {
                shouldThrow<InvalidInputException> { DisplayName(name) }.code shouldBe
                    ValidationErrorCode.INVALID_DISPLAY_NAME
            }
        }

        expect("a display name preserves its exact text including supplementary characters") {
            val name = "  Łódź 🚀  "
            DisplayName(name).value shouldBe name
        }
    })
