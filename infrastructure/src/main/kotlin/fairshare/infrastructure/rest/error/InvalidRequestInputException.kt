package fairshare.infrastructure.rest.error

import fairshare.domain.validation.InvalidInputException

internal class InvalidRequestInputException(val field: String, val failure: InvalidInputException) :
    RuntimeException(failure)

internal inline fun <T> requestInput(field: String, factory: () -> T): T = try {
    factory()
} catch (cause: InvalidInputException) {
    throw InvalidRequestInputException(field, cause)
}
