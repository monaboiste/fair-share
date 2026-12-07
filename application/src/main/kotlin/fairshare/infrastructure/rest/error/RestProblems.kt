package fairshare.infrastructure.rest.error

import fairshare.infrastructure.rest.error.model.FieldError
import fairshare.infrastructure.rest.error.model.ProblemType
import org.springframework.context.MessageSource
import org.springframework.http.ProblemDetail
import java.net.URI
import java.util.Locale

internal class RestProblems(private val messages: MessageSource, private val origin: URI) {
    fun problem(type: ProblemType, locale: Locale): ProblemDetail =
        ProblemDetail.forStatusAndDetail(type.status, message(type.messageKey, type.defaultDetail, locale)).apply {
            this.type = origin.resolve(type.path)
            title = type.title
        }

    fun fieldError(segments: List<String>, code: String, locale: Locale): FieldError {
        val pointer = segments.joinToString(separator = "") { "/" + it.replace("~", "~0").replace("/", "~1") }
        val fragment = URI(null, null, "", null, pointer).toASCIIString()
        return FieldError(fragment, code, message(code, "Invalid request input.", locale))
    }

    private fun message(code: String, fallback: String, locale: Locale): String =
        messages.getMessage(code, null, null, locale) ?: fallback
}
