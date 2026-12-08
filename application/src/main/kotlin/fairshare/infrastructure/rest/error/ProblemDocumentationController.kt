package fairshare.infrastructure.rest.error

import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
internal class ProblemDocumentationController : ProblemDocumentationApi {

    @GetMapping("/problems/invalid-request", produces = [MediaType.TEXT_MARKDOWN_VALUE])
    // language=markdown
    override fun invalidRequest(): String = """
        # Invalid Request (400)

        The request could not be processed due to invalid input data or malformed syntax.

        ## Resolution
        * Correct the request payload or parameters before resubmitting.
        * Check the `errors` or field-level details in the response to identify invalid input.

        ## Example Response
        ```json
        {
          "type": "/problems/invalid-request",
          "title": "Invalid request",
          "status": 400,
          "detail": "Field errors identify invalid input."
        }
        ```
    """.trimIndent()

    @GetMapping("/problems/group-not-found", produces = [MediaType.TEXT_MARKDOWN_VALUE])
    // language=markdown
    override fun groupNotFound(): String = """
        # Group Not Found (404)

        The requested Group does not exist or the supplied identifier cannot address a Group.

        ## Resolution
        Use the Group's returned `Location` or check that the Group identifier was copied verbatim.
    """.trimIndent()

    @GetMapping("/problems/group-version-mismatch", produces = [MediaType.TEXT_MARKDOWN_VALUE])
    // language=markdown
    override fun groupVersionMismatch(): String = """
        # Group Version Mismatch (412)

        The supplied ETag does not match the current revision of the addressed Group.
        This request did not commit any changes.

        ## Resolution
        Fetch the Group and inspect its current state. If the change is still appropriate, explicitly resubmit
        it with the ETag returned by that GET.
    """.trimIndent()

    @GetMapping("/problems/precondition-required", produces = [MediaType.TEXT_MARKDOWN_VALUE])
    // language=markdown
    override fun preconditionRequired(): String = """
        # Precondition Required (428)

        Updating an existing Group requires an `If-Match` header.

        ## Resolution
        Fetch the Group and send exactly one strong ETag from its GET response in `If-Match`. Keep the ETag
        with the Group URL it was fetched from.
        Do not send a weak tag, wildcard, or list.
    """.trimIndent()

    @GetMapping("/problems/invalid-group", produces = [MediaType.TEXT_MARKDOWN_VALUE])
    // language=markdown
    override fun invalidGroup(): String = """
        # Invalid Group (422)

        The request is structurally valid, but a Group input does not meet its requirements.

        ## Resolution
        Use the `errors` pointers and codes to correct the indicated fields before resubmitting:

        * `error.validation.blank-display-name`: Supply a nonblank group display name.
        * `error.validation.invalid-display-name`: Supply a display name containing valid Unicode text.
        * `error.validation.unsupported-currency`: Supply a supported uppercase ISO 4217 Settlement currency.
    """.trimIndent()

    @GetMapping("/problems/internal-error", produces = [MediaType.TEXT_MARKDOWN_VALUE])
    // language=markdown
    override fun internalError(): String = """
        # Internal Server Error (500)

        An unexpected error occurred on the server while processing the request.

        ## Resolution
        * A `500` or lost response to a write does not guarantee rollback. Refresh and inspect the current state
          of the resource before considering resubmission. Never automatically retry a write.
        * If a Group creation response is lost before you receive its identifier, the API cannot confirm whether
          that Group was created.
        * Safe/idempotent operations (`GET`) can be retried after a short delay.

        ## Example Response
        ```json
        {
          "type": "/problems/internal-error",
          "title": "Internal server error",
          "status": 500,
          "detail": "An unexpected error occurred."
        }
        ```
    """.trimIndent()
}
