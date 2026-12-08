package fairshare.infrastructure.rest.groups

import fairshare.config.GroupConfiguration.EstablishGroupConfig
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.persistence.PersistenceConfiguration
import fairshare.infrastructure.persistence.PersistenceTestConfiguration
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import fairshare.infrastructure.rest.error.expectFieldError
import fairshare.infrastructure.rest.error.expectProblem
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.spring.SpringRootTestExtension
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

@WebMvcTest(
    controllers = [CreateGroupController::class],
    properties = [
        "fair-share.rest.problem-origin=https://docs.example.org",
        "fair-share.persistence.sqlite.busy-timeout-millis=5000",
        "fair-share.persistence.sqlite.synchronous=FULL",
    ],
)
@ContextConfiguration(
    classes = [
        CreateGroupController::class,
        RestMvcTestConfiguration::class,
        EstablishGroupConfig::class,
        PersistenceConfiguration::class,
        PersistenceTestConfiguration::class,
        CreateGroupMvcTest.Config::class,
    ],
)
@ApplyExtension(SpringRootTestExtension::class)
class CreateGroupMvcTest : BehaviorSpec() {
    @Autowired
    private lateinit var mvc: MockMvc

    @TestConfiguration(proxyBeanMethods = false)
    class Config {
        @Bean
        fun clock(): Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    }

    init {
        given("a valid Group creation request") {
            val body = WEEKEND_TRIP_BODY

            `when`("the Group is created") {
                val creation = mvc.post("/groups") {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                }

                then("the response contains only the Group identifier and its Location, without an ETag") {
                    creation.andExpect { status { isCreated() } }
                    val groupId = GroupId(creation.andReturn().response.groupId())

                    creation.andExpect {
                        content {
                            contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                            json("""{"groupId":"${groupId.value}"}""", JsonCompareMode.STRICT)
                        }
                        header {
                            string(HttpHeaders.LOCATION, "/groups/${groupId.value}")
                            doesNotExist(HttpHeaders.ETAG)
                        }
                    }
                }
            }
        }

        for (case in invalidRequestCases()) {
            given("a Group creation request where ${case.description}") {
                `when`("the request is submitted") {
                    val response = mvc.post("/groups") {
                        contentType = MediaType.APPLICATION_JSON
                        content = case.body
                    }

                    then("the invalid-request problem identifies the field or object when ${case.description}") {
                        response.expectProblem(400, "invalid-request")
                            .expectFieldError(case.pointer, case.errorCode)
                    }
                }
            }
        }

        for ((description, body) in unreadableBodyCases()) {
            given("a Group creation request where $description") {
                `when`("the request is submitted") {
                    val response = mvc.post("/groups") {
                        contentType = MediaType.APPLICATION_JSON
                        content = body
                    }

                    then("the invalid-request problem has no field errors when $description") {
                        response.expectProblem(400, "invalid-request")
                            .andExpect { jsonPath("$.errors") { doesNotExist() } }
                    }
                }
            }
        }

        given("a structurally valid Group creation request with a blank display name") {
            val body = """{"displayName":" ","settlementCurrency":"PLN"}"""

            `when`("the request is submitted") {
                val response = mvc.post("/groups") {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    locale(Locale.ENGLISH)
                }

                then("the blank display name is reported as an invalid Group value") {
                    response
                        .expectProblem(422, "invalid-group")
                        .expectFieldError("#/displayName", "error.validation.blank-display-name")
                        .andExpect {
                            jsonPath("$.errors[0].detail") { value("The display name must not be blank.") }
                        }
                }
            }
        }

        given("a group creation request with an escaped unpaired surrogate in the display name") {
            val body = """{"displayName":"Trip \uD800","settlementCurrency":"PLN"}"""

            `when`("the request is submitted") {
                val response = mvc.post("/groups") {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    locale(Locale.ENGLISH)
                }

                then("the display name is reported as an invalid domain value") {
                    response.expectProblem(422, "invalid-group")
                        .expectFieldError("#/displayName", "error.validation.invalid-display-name")
                        .andExpect {
                            jsonPath("$.errors[0].detail") {
                                value("The display name must contain valid Unicode text.")
                            }
                        }
                }
            }
        }

        given("a group creation request with an escaped unpaired surrogate in the settlement currency") {
            val body = """{"displayName":"Weekend trip","settlementCurrency":"PL\uD800"}"""

            `when`("the request is submitted") {
                val response = mvc.post("/groups") {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                }

                then("the currency is reported as unsupported without echoing the rejected value") {
                    response.expectProblem(422, "invalid-group")
                        .expectFieldError("#/settlementCurrency", "error.validation.unsupported-currency")
                        .andExpect { content { string(not(containsString("PL\\uD800"))) } }
                }
            }
        }

        given("an unsupported currency, a Canadian French locale, and an untrusted request Host") {
            val rejectedValue = "private rejected input"
            val body = """{"displayName":"Weekend trip","settlementCurrency":"$rejectedValue"}"""

            `when`("the request is submitted") {
                val response = mvc.post("/groups") {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    locale(Locale.CANADA_FRENCH)
                    header(HttpHeaders.HOST, "untrusted.example.org")
                }

                then("the localized problem uses the internal origin and does not echo the rejected input") {
                    response.expectProblem(422, "invalid-group")
                        .expectFieldError("#/settlementCurrency", "error.validation.unsupported-currency")
                        .andExpect {
                            jsonPath("$.errors[0].detail") { value("La devise n’est pas prise en charge.") }
                            content { string(not(containsString(rejectedValue))) }
                        }
                }
            }
        }
    }
}

private fun unreadableBodyCases() = mapOf(
    "the body is empty" to "",
    "the body is null" to "null",
    "the root is an array" to "[]",
    "the object is incomplete" to "{",
    "a property occurs twice" to """{"displayName":"First","displayName":"Second","settlementCurrency":"PLN"}""",
    "there is trailing JSON" to "$WEEKEND_TRIP_BODY {}",
)

private const val VALID_NAME = """"displayName":"Weekend trip""""
private const val VALID_CURRENCY = """"settlementCurrency":"PLN""""
private const val REQUIRED_FIELD = "error.validation.required-field"
private const val INVALID_TYPE = "error.validation.invalid-type"

private data class InvalidRequestCase(
    val description: String,
    val body: String,
    val pointer: String,
    val errorCode: String,
)

private fun invalidRequestCases() = listOf(
    InvalidRequestCase("currency is missing", "{$VALID_NAME}", "#", REQUIRED_FIELD),
    InvalidRequestCase("display name is missing", "{$VALID_CURRENCY}", "#", REQUIRED_FIELD),
    InvalidRequestCase(
        "display name is null",
        """{"displayName":null,$VALID_CURRENCY}""",
        "#/displayName",
        INVALID_TYPE,
    ),
    InvalidRequestCase(
        "currency is null",
        """{$VALID_NAME,"settlementCurrency":null}""",
        "#/settlementCurrency",
        INVALID_TYPE,
    ),
    InvalidRequestCase(
        "display name is a number",
        """{"displayName":42,$VALID_CURRENCY}""",
        "#/displayName",
        INVALID_TYPE,
    ),
    InvalidRequestCase(
        "currency is a boolean",
        """{$VALID_NAME,"settlementCurrency":false}""",
        "#/settlementCurrency",
        INVALID_TYPE,
    ),
    InvalidRequestCase(
        "an unknown field is present",
        """{$VALID_NAME,$VALID_CURRENCY,"extra":true}""",
        "#/extra",
        "error.validation.unsupported-field",
    ),
)
