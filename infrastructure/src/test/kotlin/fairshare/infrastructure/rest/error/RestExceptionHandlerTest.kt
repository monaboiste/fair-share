package fairshare.infrastructure.rest.error

import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.config.RestConversionConfiguration
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeTypeOf
import org.springframework.context.support.StaticMessageSource
import org.springframework.format.support.DefaultFormattingConversionService
import org.springframework.http.ProblemDetail
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import java.net.URI

class RestExceptionHandlerTest :
    ExpectSpec({
        expect("missing translations still produce a safe internal error detail") {
            val handler = RestExceptionHandler(StaticMessageSource(), URI.create("https://docs.example.org"))
            val request = ServletWebRequest(MockHttpServletRequest())

            val response = handler.handleUnexpected(IllegalStateException("Private storage details"), request)

            response?.body.shouldBeTypeOf<ProblemDetail>().detail shouldBe "An unexpected error occurred."
        }

        expect("a type mismatch is not a missing Group unless it targets a Group path variable") {
            val handler = RestExceptionHandler(StaticMessageSource(), URI.create("https://docs.example.org"))
            val conversionService = DefaultFormattingConversionService()
            RestConversionConfiguration().addFormatters(conversionService)
            val mvc = MockMvcBuilders.standaloneSetup(OtherArgumentsController())
                .setControllerAdvice(handler)
                .setConversionService(conversionService)
                .build()

            for (request in listOf(get("/items/invalid"), get("/items").param("groupId", "invalid"))) {
                mvc.perform(request)
                    .andExpect { it.resolvedException.shouldBeTypeOf<MethodArgumentTypeMismatchException>() }
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value("https://docs.example.org/problems/invalid-request"))
            }
        }
    })

@RestController
private class OtherArgumentsController {
    @GetMapping("/items/{itemId}")
    fun getItem(@PathVariable("itemId") itemId: Int): String = itemId.toString()

    @GetMapping("/items")
    fun listItems(@RequestParam("groupId") groupId: GroupId): String = groupId.value
}
