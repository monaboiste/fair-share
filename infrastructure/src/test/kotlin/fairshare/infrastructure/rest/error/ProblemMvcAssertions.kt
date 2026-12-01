package fairshare.infrastructure.rest.error

import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl

internal fun ResultActionsDsl.expectProblem(statusCode: Int, slug: String): ResultActionsDsl = andExpect {
    status { isEqualTo(statusCode) }
    content { contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON) }
    jsonPath("$.status") { value(statusCode) }
    jsonPath("$.type") { value("https://docs.example.org/problems/$slug") }
    jsonPath("$.code") { doesNotExist() }
}

internal fun ResultActionsDsl.expectFieldError(pointer: String, code: String): ResultActionsDsl = andExpect {
    jsonPath("$.errors[0].pointer") { value(pointer) }
    jsonPath("$.errors[0].code") { value(code) }
    jsonPath("$.errors[0].detail") { isNotEmpty() }
}
