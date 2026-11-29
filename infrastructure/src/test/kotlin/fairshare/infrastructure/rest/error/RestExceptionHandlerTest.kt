package fairshare.infrastructure.rest.error

import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeTypeOf
import org.springframework.context.support.StaticMessageSource
import org.springframework.http.ProblemDetail
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.ServletWebRequest
import java.net.URI

class RestExceptionHandlerTest :
    ExpectSpec({
        expect("missing translations still produce a safe internal error detail") {
            val handler = RestExceptionHandler(StaticMessageSource(), URI.create("https://docs.example.org"))
            val request = ServletWebRequest(MockHttpServletRequest())

            val response = handler.handleUnexpected(IllegalStateException("Private storage details"), request)

            response?.body.shouldBeTypeOf<ProblemDetail>().detail shouldBe "An unexpected error occurred."
        }
    })
