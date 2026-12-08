package fairshare.domain.groups

import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import java.nio.charset.StandardCharsets

/**
 * A nonblank display name containing valid Unicode text, preserved without normalization.
 *
 * @throws InvalidInputException if [value] is blank or contains an unpaired surrogate.
 */
@JvmInline
public value class DisplayName(public val value: String) {
    init {
        if (value.isBlank()) {
            throw InvalidInputException(ValidationErrorCode.BLANK_DISPLAY_NAME, "Group display name is blank")
        }
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw InvalidInputException(
                ValidationErrorCode.INVALID_DISPLAY_NAME,
                "Group display name contains an unpaired surrogate",
            )
        }
    }
}
