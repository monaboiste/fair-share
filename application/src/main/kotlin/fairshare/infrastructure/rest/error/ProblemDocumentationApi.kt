package fairshare.infrastructure.rest.error

internal interface ProblemDocumentationApi {
    fun invalidRequest(): String

    fun groupNotFound(): String

    fun groupVersionMismatch(): String

    fun preconditionRequired(): String

    fun invalidGroup(): String

    fun internalError(): String
}
