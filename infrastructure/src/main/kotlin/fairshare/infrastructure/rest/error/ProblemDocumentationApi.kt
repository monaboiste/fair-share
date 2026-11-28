package fairshare.infrastructure.rest.error

internal interface ProblemDocumentationApi {
    fun invalidRequest(): String

    fun groupNotFound(): String

    fun invalidGroup(): String

    fun internalError(): String
}
