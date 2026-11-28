package fairshare.infrastructure.rest.groups.model

import fairshare.domain.validation.InvalidInputException

/** Raised only while converting a Group request field with a domain factory. */
internal class InvalidGroupRequestException(val field: String, cause: InvalidInputException) : RuntimeException(cause) {
    val code: String = cause.code.id
}
