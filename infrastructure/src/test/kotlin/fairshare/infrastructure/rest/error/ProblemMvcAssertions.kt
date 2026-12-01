package fairshare.infrastructure.rest.error

import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

internal fun ResultActions.expectProblem(statusCode: Int, slug: String): ResultActions =
    andExpect(status().`is`(statusCode))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(statusCode))
        .andExpect(jsonPath("$.type").value("https://docs.example.org/problems/$slug"))
        .andExpect(jsonPath("$.code").doesNotExist())

internal fun ResultActions.expectFieldError(pointer: String, code: String): ResultActions =
    andExpect(jsonPath("$.errors[0].pointer").value(pointer))
        .andExpect(jsonPath("$.errors[0].code").value(code))
        .andExpect(jsonPath("$.errors[0].detail").isNotEmpty())
