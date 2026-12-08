package fairshare.infrastructure.rest.error

import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupVersionMismatchException
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.error.model.ProblemType
import org.slf4j.LoggerFactory
import org.springframework.beans.TypeMismatchException
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.MessageSource
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import tools.jackson.databind.exc.MismatchedInputException
import tools.jackson.databind.exc.UnrecognizedPropertyException
import java.net.URI

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
internal class RestExceptionHandler(
    messages: MessageSource,
    @Value($$"${fair-share.rest.problem-origin}")
    private val problemOrigin: URI,
) : ResponseEntityExceptionHandler() {
    private val log = LoggerFactory.getLogger(RestExceptionHandler::class.java)
    private val problems = RestProblems(messages, problemOrigin)

    override fun handleHttpMessageNotReadable(
        ex: HttpMessageNotReadableException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val problem = problems.problem(ProblemType.INVALID_REQUEST, request.locale)
        val cause = ex.cause

        if (cause is MismatchedInputException) {
            val segments = buildList {
                for (reference in cause.path) {
                    add(reference.propertyName ?: reference.index.toString())
                }
            }

            if (segments.isNotEmpty()) {
                val code = if (cause is UnrecognizedPropertyException) UNSUPPORTED_FIELD else INVALID_TYPE
                problem.setProperty("errors", listOf(problems.fieldError(segments, code, request.locale)))
            }
        }

        return handleExceptionInternal(ex, problem, headers, status, request)
    }

    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val problem = problems.problem(ProblemType.INVALID_REQUEST, request.locale)
        val errors = buildList {
            for (error in ex.bindingResult.fieldErrors) {
                val segments = FIELD_PATH.findAll(error.field).map { it.value }.toList()

                if (error.code == "NotNull") {
                    add(problems.fieldError(segments.dropLast(1), REQUIRED_FIELD, request.locale))
                } else {
                    add(problems.fieldError(segments, INVALID_VALUE, request.locale))
                }
            }

            for (ignored in ex.bindingResult.globalErrors) {
                add(problems.fieldError(emptyList(), INVALID_VALUE, request.locale))
            }
        }

        problem.setProperty("errors", errors)

        return handleExceptionInternal(ex, problem, headers, status, request)
    }

    override fun handleTypeMismatch(
        ex: TypeMismatchException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        if (ex is MethodArgumentTypeMismatchException &&
            ex.requiredType == GroupId::class.java &&
            ex.parameter.hasParameterAnnotation(PathVariable::class.java)
        ) {
            return handleGroupNotFound(ex, request)
        }

        return super.handleTypeMismatch(ex, headers, status, request)
    }

    @ExceptionHandler(GroupNotFoundException::class)
    fun handleGroupNotFound(ex: RuntimeException, request: WebRequest): ResponseEntity<Any>? =
        requestProblem(ex, ProblemType.GROUP_NOT_FOUND, request)

    @ExceptionHandler(GroupVersionMismatchException::class)
    fun handleGroupVersionMismatch(ex: GroupVersionMismatchException, request: WebRequest): ResponseEntity<Any>? =
        requestProblem(ex, ProblemType.GROUP_VERSION_MISMATCH, request)

    @ExceptionHandler(RequestProblemException::class)
    fun handleRequestProblem(ex: RequestProblemException, request: WebRequest): ResponseEntity<Any>? =
        requestProblem(ex, ex.type, request)

    @ExceptionHandler(InvalidRequestInputException::class)
    fun handleInvalidRequestInput(ex: InvalidRequestInputException, request: WebRequest): ResponseEntity<Any>? {
        val type = ProblemType.INVALID_GROUP
        val problem = problems.problem(type, request.locale)
        val fieldError = problems.fieldError(listOf(ex.field), ex.failure.code.id, request.locale)
        problem.setProperty("errors", listOf(fieldError))
        return handleExceptionInternal(ex, problem, HttpHeaders(), type.status, request)
    }

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(ex: Exception, request: WebRequest): ResponseEntity<Any>? =
        handleExceptionInternal(ex, null, HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request)

    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val responseBody = when (statusCode) {
            HttpStatus.BAD_REQUEST -> {
                if (ex is MissingRequestHeaderException &&
                    ex.headerName.equals(HttpHeaders.IF_MATCH, ignoreCase = true) &&
                    !ex.isMissingAfterConversion
                ) {
                    return requestProblem(ex, ProblemType.PRECONDITION_REQUIRED, request)
                }
                (body as? ProblemDetail)
                    ?.takeIf { it.type == problemOrigin.resolve(ProblemType.INVALID_REQUEST.path) }
                    ?: problems.problem(ProblemType.INVALID_REQUEST, request.locale)
            }

            HttpStatus.INTERNAL_SERVER_ERROR -> {
                log.error("Unexpected REST failure", ex)
                problems.problem(ProblemType.INTERNAL_ERROR, request.locale)
            }

            else -> body
        }

        return super.handleExceptionInternal(ex, responseBody, headers, statusCode, request)
    }

    private fun requestProblem(ex: Exception, type: ProblemType, request: WebRequest): ResponseEntity<Any>? {
        val headers = HttpHeaders().apply {
            when (type) {
                ProblemType.GROUP_NOT_FOUND -> setCacheControl(CacheControl.noCache().cachePrivate())
                ProblemType.PRECONDITION_REQUIRED -> setCacheControl(CacheControl.noStore())
                else -> Unit
            }
        }
        return handleExceptionInternal(ex, problems.problem(type, request.locale), headers, type.status, request)
    }

    private companion object {
        const val REQUIRED_FIELD = "error.validation.required-field"
        const val INVALID_TYPE = "error.validation.invalid-type"
        const val UNSUPPORTED_FIELD = "error.validation.unsupported-field"
        const val INVALID_VALUE = "error.validation.invalid-value"

        val FIELD_PATH = Regex("[^.\\[\\]]+")
    }
}
