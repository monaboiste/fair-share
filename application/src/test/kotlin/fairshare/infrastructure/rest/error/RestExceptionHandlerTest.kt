package fairshare.infrastructure.rest.error

import fairshare.domain.groups.GroupId
import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import fairshare.infrastructure.rest.config.RestConversionConfiguration
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeTypeOf
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.not
import org.springframework.boot.test.context.TestComponent
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.context.support.StaticMessageSource
import org.springframework.format.support.DefaultFormattingConversionService
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.validation.Validator
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.WebDataBinder
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.InitBinder
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import java.net.URI
import java.util.Locale

class RestExceptionHandlerTest :
    ExpectSpec({
        expect("missing translations still produce a safe internal error detail") {
            val handler = RestExceptionHandler(StaticMessageSource(), URI.create("https://docs.example.org"))
            val request = ServletWebRequest(MockHttpServletRequest())

            val response = handler.handleUnexpected(IllegalStateException("Private storage details"), request)

            response?.body.shouldBeTypeOf<ProblemDetail>().detail shouldBe "An unexpected error occurred."
        }

        expect("an unexpected write failure has a localized safe detail and no Location") {
            val failure = IllegalStateException("Private write diagnostics")
            val mvc = failureMvc(failure)

            mvc.post("/failing-operation") {
                locale(Locale.CANADA_FRENCH)
            }
                .expectSafeInternalError("Une erreur inattendue est survenue.", checkNotNull(failure.message))
                .andExpect { header { doesNotExist(HttpHeaders.LOCATION) } }
        }

        expect("validation of a persisted value is not a caller error and does not expose diagnostics") {
            val failure = InvalidInputException(ValidationErrorCode.UNSUPPORTED_CURRENCY, "Private stored value")
            val mvc = failureMvc(failure)

            mvc.get("/failing-operation") {
                header(HttpHeaders.IF_NONE_MATCH, "\"previous\"")
                locale(Locale.ENGLISH)
            }
                .expectSafeInternalError("An unexpected error occurred.", checkNotNull(failure.message))
        }

        expect("an IllegalArgumentException raised by an operation is not a path error") {
            val failure = IllegalArgumentException("Private query diagnostics")
            val mvc = failureMvc(failure)

            mvc.get("/failing-operation") {
                locale(Locale.ENGLISH)
            }
                .expectSafeInternalError("An unexpected error occurred.", checkNotNull(failure.message))
        }

        expect("each object-level validation error points to the request root alongside field errors") {
            val handler = RestExceptionHandler(StaticMessageSource(), URI.create("https://docs.example.org"))
            val mvc = MockMvcBuilders.standaloneSetup(DayRangeController())
                .setControllerAdvice(handler)
                .build()

            mvc.perform(post("/day-ranges").param("start", "33").param("end", "2").param("label", " "))
                .andExpect { it.resolvedException.shouldBeTypeOf<MethodArgumentNotValidException>() }
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].pointer").value(containsInAnyOrder("#/label", "#", "#")))
                .andExpect(jsonPath("$.errors[*].code").value(everyItem(equalTo("error.validation.invalid-value"))))
        }

        expect("a JSON type mismatch in an array points to the rejected item's index") {
            val handler = RestExceptionHandler(StaticMessageSource(), URI.create("https://docs.example.org"))
            val mvc = MockMvcBuilders.standaloneSetup(OtherArgumentsController())
                .setControllerAdvice(handler)
                .build()

            mvc.perform(post("/items").contentType(MediaType.APPLICATION_JSON).content("""[1,"invalid"]"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].pointer").value("#/1"))
                .andExpect(jsonPath("$.errors[0].code").value("error.validation.invalid-type"))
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

private fun failureMvc(failure: RuntimeException) = MockMvcBuilders.standaloneSetup(FailingOperationController(failure))
    .setControllerAdvice(
        RestExceptionHandler(
            ResourceBundleMessageSource().apply {
                setBasename("messages")
                setDefaultEncoding("UTF-8")
                setFallbackToSystemLocale(false)
            },
            URI.create("https://docs.example.org"),
        ),
    )
    .build()

private fun ResultActionsDsl.expectSafeInternalError(detail: String, diagnostic: String): ResultActionsDsl =
    expectProblem(500, "internal-error").andExpect {
        jsonPath("$.title") { value("Internal server error") }
        jsonPath("$.detail") { value(detail) }
        jsonPath("$.errors") { doesNotExist() }
        header { doesNotExist(HttpHeaders.ETAG) }
        content { string(not(containsString(diagnostic))) }
    }

@TestComponent
@RestController
private class FailingOperationController(private val failure: RuntimeException) {
    @RequestMapping("/failing-operation")
    fun fail(): Nothing = throw failure
}

@TestComponent
@RestController
private class DayRangeController {
    @InitBinder("dayRange")
    fun addDayRangeValidator(binder: WebDataBinder) {
        binder.addValidators(
            Validator.forInstanceOf(DayRange::class.java) { range, errors ->
                if (range.start > range.end) errors.reject("RangeOrder")
                if (range.start !in 1..31 || range.end !in 1..31) errors.reject("DayOutsideMonth")
            },
        )
    }

    @PostMapping("/day-ranges")
    fun submit(@Valid @ModelAttribute("dayRange") range: DayRange): String = "${range.start}..${range.end}"
}

private data class DayRange(val start: Int, val end: Int, @field:NotBlank val label: String)

@TestComponent
@RestController
private class OtherArgumentsController {
    @GetMapping("/items/{itemId}")
    fun getItem(@PathVariable("itemId") itemId: Int): String = itemId.toString()

    @GetMapping("/items")
    fun listItems(@RequestParam("groupId") groupId: GroupId): String = groupId.value

    @PostMapping("/items")
    fun submitItems(@RequestBody items: List<Int>): Int = items.size
}
