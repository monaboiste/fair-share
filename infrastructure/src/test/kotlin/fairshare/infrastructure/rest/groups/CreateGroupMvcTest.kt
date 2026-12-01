package fairshare.infrastructure.rest.groups

import fairshare.application.events.commands.LoadEvents
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import fairshare.infrastructure.rest.config.GroupApplicationTestConfiguration
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import fairshare.infrastructure.rest.error.expectFieldError
import fairshare.infrastructure.rest.error.expectProblem
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.engine.concurrency.TestExecutionMode
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.util.JsonPathExpectationsHelper
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.Locale

@GroupMvcTest
@ContextConfiguration(
    classes = [
        RestMvcTestConfiguration::class,
        GroupApplicationTestConfiguration::class,
        CreateGroupController::class,
        GetGroupController::class,
    ],
)
@ApplyExtension(SpringExtension::class)
class CreateGroupMvcTest : BehaviorSpec() {
    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var loadEvents: LoadEvents

    @Autowired
    private lateinit var jdbc: NamedParameterJdbcTemplate

    init {
        testExecutionMode = TestExecutionMode.Sequential

        given("a valid Group creation request") {
            `when`("the request is submitted") {
                then("the established Group is persisted and retrievable at its Location") {
                    val creation = postGroup(VALID_BODY).andExpect(status().isCreated())
                    val response = creation.andReturn().response
                    val groupId = groupIdFrom(response.contentAsString)
                    val location = response.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
                    val tag = response.getHeader(HttpHeaders.ETAG).shouldNotBeNull()

                    location shouldBe "/groups/${groupId.value}"
                    creation.expectInitialGroupTag(groupId).expectGroupSnapshot(groupId, "Weekend trip", "PLN")

                    val stream = loadEvents.load(StreamId(groupId.value)).shouldNotBeNull()
                    stream.revision shouldBe StreamRevision(1)
                    stream.events.single().payload shouldBe
                        GroupEstablished(DisplayName("Weekend trip"), Currency.of("PLN"))

                    mvc.perform(get(location))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.ETAG, tag))
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
                }

                then("a supplementary Unicode character is preserved in the representation") {
                    val creation = postGroup("""{"displayName":"Trip \uD83D\uDE80","settlementCurrency":"PLN"}""")
                        .andExpect(status().isCreated())
                    val groupId = groupIdFrom(creation.andReturn().response.contentAsString)

                    creation.expectGroupSnapshot(groupId, "Trip 🚀", "PLN")
                }
            }
        }

        given("an invalid Group creation request") {
            `when`("a field fails structural validation") {
                for (case in invalidRequestCases()) {
                    then("the response identifies the field or containing object when ${case.description}") {
                        expectNoDurableChanges {
                            postGroup(case.body)
                                .expectProblem(400, "invalid-request")
                                .expectFieldError(case.pointer, case.errorCode)
                        }
                    }
                }
            }

            `when`("the JSON body cannot be read as a Group creation request") {
                val bodies = mapOf(
                    "the body is empty" to "",
                    "the body is null" to "null",
                    "the root is an array" to "[]",
                    "the object is incomplete" to "{",
                    "a property occurs twice" to
                        """{"displayName":"First","displayName":"Second","settlementCurrency":"PLN"}""",
                    "there is trailing JSON" to "${VALID_BODY} {}",
                )
                for ((description, body) in bodies) {
                    then("the response does not invent a field error when $description") {
                        expectNoDurableChanges {
                            postGroup(body)
                                .expectProblem(400, "invalid-request")
                                .andExpect(jsonPath("$.errors").doesNotExist())
                        }
                    }
                }
            }

            `when`("a structurally valid field violates a domain rule") {
                then("a blank display name is reported as an invalid Group value") {
                    expectNoDurableChanges {
                        postGroup("""{"displayName":" ","settlementCurrency":"PLN"}""")
                            .expectProblem(422, "invalid-group")
                            .expectFieldError("#/displayName", "error.validation.blank-display-name")
                            .andExpect(jsonPath("$.errors[0].detail").value("The display name must not be blank."))
                    }
                }

                then("an unsupported currency is reported in the requested language without echoing the input") {
                    expectNoDurableChanges {
                        postGroup(
                            """{"displayName":"Weekend trip","settlementCurrency":"private rejected input"}""",
                            Locale.CANADA_FRENCH,
                        )
                            .expectProblem(422, "invalid-group")
                            .expectFieldError("#/settlementCurrency", "error.validation.unsupported-currency")
                            .andExpect(jsonPath("$.errors[0].detail").value("La devise n’est pas prise en charge."))
                            .andExpect(content().string(not(containsString("private rejected input"))))
                    }
                }
            }
        }
    }

    private fun postGroup(body: String, locale: Locale = Locale.ENGLISH): ResultActions = mvc.perform(
        post("/groups")
            .header(HttpHeaders.HOST, "untrusted.example.org")
            .locale(locale)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body),
    )

    private fun groupIdFrom(body: String): GroupId =
        GroupId(JsonPathExpectationsHelper("$.groupId").evaluateJsonPath(body, String::class.java))

    private fun expectNoDurableChanges(request: () -> Unit) {
        val before = durableRowCounts()
        request()
        durableRowCounts() shouldBe before
    }

    private fun durableRowCounts(): Map<String, Any?> = jdbc.jdbcTemplate.queryForMap(
        """
        SELECT (SELECT count(*) FROM event_stream) AS streams,
               (SELECT count(*) FROM event) AS events,
               (SELECT count(*) FROM group_view) AS views
        """.trimIndent(),
    )
}

private const val VALID_BODY = """{"displayName":"Weekend trip","settlementCurrency":"PLN"}"""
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
        "display name contains an unpaired surrogate",
        """{"displayName":"Trip \uD800",$VALID_CURRENCY}""",
        "#/displayName",
        "error.validation.invalid-value",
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
