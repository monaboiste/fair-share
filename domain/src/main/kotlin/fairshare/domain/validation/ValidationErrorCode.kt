package fairshare.domain.validation

/** Identifies a domain input validation failure independently of its diagnostic message. */
public enum class ValidationErrorCode(
    /** Stable error identifier. */
    public val id: String,
) {
    /** A display name contains no non-whitespace characters. */
    BLANK_DISPLAY_NAME("error.validation.blank-display-name"),

    /** A display name contains an unpaired surrogate. */
    INVALID_DISPLAY_NAME("error.validation.invalid-display-name"),

    /** Currency code is unknown, malformed, or has no defined minor units. */
    UNSUPPORTED_CURRENCY("error.validation.unsupported-currency"),

    /** Amount has more fractional digits than the currency allows. */
    EXCESS_PRECISION("error.validation.excess-precision"),
}
