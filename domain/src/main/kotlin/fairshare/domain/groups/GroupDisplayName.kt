package fairshare.domain.groups

import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode

/** A nonblank display name, preserved without normalization. */
@JvmInline
public value class GroupDisplayName private constructor(public val value: String) {
    public companion object {
        /**
         * Preserves [value] exactly as provided.
         *
         * @throws InvalidInputException if the display name is blank.
         */
        public fun of(value: String): GroupDisplayName {
            if (value.isBlank()) {
                throw InvalidInputException(ValidationErrorCode.BLANK_DISPLAY_NAME, "Group display name is blank")
            }
            return GroupDisplayName(value)
        }
    }
}
