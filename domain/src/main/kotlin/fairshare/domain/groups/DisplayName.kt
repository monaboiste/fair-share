package fairshare.domain.groups

import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode

/**
 * A nonblank display name, preserved without normalization.
 *
 * @throws InvalidInputException if [value] is blank.
 */
@JvmInline
public value class DisplayName(public val value: String) {
    init {
        if (value.isBlank()) {
            throw InvalidInputException(ValidationErrorCode.BLANK_DISPLAY_NAME, "Group display name is blank")
        }
    }
}
