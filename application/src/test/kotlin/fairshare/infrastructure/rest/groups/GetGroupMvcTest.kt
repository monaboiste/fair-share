package fairshare.infrastructure.rest.groups

import fairshare.config.GroupConfiguration.ChangeSettlementCurrencyConfig
import fairshare.config.GroupConfiguration.EstablishGroupConfig
import fairshare.config.GroupConfiguration.GetGroupConfig
import fairshare.infrastructure.persistence.PersistenceConfiguration
import fairshare.infrastructure.persistence.PersistenceTestConfiguration
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import fairshare.infrastructure.rest.error.expectFieldError
import fairshare.infrastructure.rest.error.expectProblem
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.datatest.withData
import io.kotest.extensions.spring.SpringRootTestExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.util.JsonPathExpectationsHelper
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID

@WebMvcTest(
    controllers = [CreateGroupController::class, GetGroupController::class, ChangeSettlementCurrencyController::class],
    properties = [
        "fair-share.rest.problem-origin=https://docs.example.org",
        "fair-share.persistence.sqlite.busy-timeout-millis=5000",
        "fair-share.persistence.sqlite.synchronous=FULL",
    ],
)
@ContextConfiguration(
    classes = [
        CreateGroupController::class,
        GetGroupController::class,
        ChangeSettlementCurrencyController::class,
        RestMvcTestConfiguration::class,
        EstablishGroupConfig::class,
        GetGroupConfig::class,
        ChangeSettlementCurrencyConfig::class,
        PersistenceConfiguration::class,
        PersistenceTestConfiguration::class,
        GetGroupMvcTest.Config::class,
    ],
)
@ApplyExtension(SpringRootTestExtension::class)
class GetGroupMvcTest : BehaviorSpec() {
    @Autowired
    private lateinit var mvc: MockMvc

    @TestConfiguration(proxyBeanMethods = false)
    class Config {
        @Bean
        fun clock(): Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    }

    init {
        given("a Group created through the REST API") {
            val creation = establishWeekendTrip()
            val groupId = creation.groupId()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()

            `when`("its Location is requested without a validator") {
                val response = mvc.get(location)

                then("the Group representation and its initial ETag are returned with private revalidation") {
                    location shouldBe "/groups/$groupId"
                    response.andExpect { status { isOk() } }
                        .expectInitialGroupTag()
                        .expectPrivateRevalidation()
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
                }
            }
        }

        given("a Group created with quotes, a backslash and Unicode in its display name") {
            val creation = createGroup("""{"displayName":"\"Łódź\" \\ \uD83D\uDE80","settlementCurrency":"PLN"}""")
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()

            `when`("the Group representation is requested") {
                val response = mvc.get(location)

                then("the UTF-8 JSON response preserves the display name") {
                    response.andExpect {
                        status { isOk() }
                        content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
                    }
                    val body = response.andReturn().response.contentAsByteArray.decodeToString(
                        throwOnInvalidSequence = true,
                    )
                    JsonPathExpectationsHelper("$.displayName").assertValue(body, "\"Łódź\" \\ 🚀")
                }
            }
        }

        given("a Group with an escape-sensitive display name and its current validator") {
            val creation = createGroup(
                """{"displayName":"\"Łódź\" \\ \uD83D\uDE80\u0000\u001a\n\t","settlementCurrency":"PLN"}""",
            )
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val before = readGroup(location)
            val originalTag = before.getHeader(HttpHeaders.ETAG).shouldNotBeNull()

            `when`("a caller keeps and then changes the Settlement currency") {
                changeCurrency(location, originalTag, "PLN")
                val afterNoOp = readGroup(location)
                changeCurrency(location, originalTag, "EUR")
                val afterChange = readGroup(location)

                then("both successes are empty and only the real change advances the GET validator") {
                    afterNoOp.getHeader(HttpHeaders.ETAG) shouldBe originalTag
                    afterNoOp.contentAsByteArray shouldBe before.contentAsByteArray
                    (afterChange.getHeader(HttpHeaders.ETAG).shouldNotBeNull() == originalTag) shouldBe false
                    JsonPathExpectationsHelper("$.settlementCurrency").assertValue(afterChange.contentAsString, "EUR")
                    JsonPathExpectationsHelper("$.displayName").assertValue(
                        afterChange.contentAsString,
                        "\"Łódź\" \\ 🚀\u0000\u001a\n\t",
                    )
                }
            }
        }

        given("an established Group and a caller holding its first validator") {
            val location = establishWeekendTrip().getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val oldTag = getCurrentTag(location)
            changeCurrency(location, oldTag, "EUR")

            `when`("the caller submits the current currency using that older validator") {
                val stale = requestCurrency(location, """{"settlementCurrency":"EUR"}""", oldTag)

                then("the stale request is rejected and an explicit resubmission with a fresh validator succeeds") {
                    stale.expectProblem(412, "group-version-mismatch")
                        .andExpect { jsonPath("$.errors") { doesNotExist() } }

                    val fresh = getCurrentTag(location)
                    changeCurrency(location, fresh, "CHF")
                    val latest = readGroup(location)
                    JsonPathExpectationsHelper("$.settlementCurrency").assertValue(latest.contentAsString, "CHF")
                }
            }
        }

        given("structurally invalid currency changes with a missing precondition and invalid path") {
            withData(
                nameFn = { it.first },
                "empty body" to "",
                "invalid JSON" to "{",
                "missing currency" to """{}""",
                "null currency" to """{"settlementCurrency":null}""",
                "non-string currency" to """{"settlementCurrency":123}""",
                "unknown field" to """{"settlementCurrency":"EUR","extra":true}""",
            ) { (_, body) ->
                requestCurrency("/groups/not-a-group", body).expectProblem(400, "invalid-request")
            }
        }

        given("a valid Group path and a structurally valid but unsupported currency") {
            val location = "/groups/${UUID.randomUUID()}"
            val body = """{"settlementCurrency":"ZZZ"}"""

            `when`("no If-Match header is sent") {
                val response = requestCurrency(location, body)

                then("the missing precondition is reported before intrinsic validation") {
                    response.expectProblem(428, "precondition-required").andExpect {
                        header { string(HttpHeaders.CACHE_CONTROL, "no-store") }
                        jsonPath("$.detail") { value("Supply the Group ETag in the If-Match header.") }
                        jsonPath("$.errors") { doesNotExist() }
                    }
                }
            }
        }

        given("a valid Group path and an unsupported precondition") {
            val location = "/groups/${UUID.randomUUID()}"
            val body = """{"settlementCurrency":"ZZZ"}"""

            withData(
                nameFn = { it.first },
                "blank" to listOf(""),
                "wildcard" to listOf("*"),
                "weak" to listOf("W/$INITIAL_GROUP_TAG"),
                "list" to listOf("$INITIAL_GROUP_TAG, $INITIAL_GROUP_TAG"),
                "duplicate lines" to listOf(INITIAL_GROUP_TAG, INITIAL_GROUP_TAG),
            ) { (_, headers) ->
                requestCurrency(location, body, *headers.toTypedArray()).expectProblem(400, "invalid-request")
            }
        }

        given("a change with an escaped unpaired surrogate in the settlement currency") {
            val location = "/groups/${UUID.randomUUID()}"
            val body = """{"settlementCurrency":"PL\uD800"}"""

            `when`("the request is submitted with a valid revision") {
                val response = requestCurrency(location, body, INITIAL_GROUP_TAG)

                then("the currency is reported as unsupported") {
                    response.expectProblem(422, "invalid-group")
                        .expectFieldError("#/settlementCurrency", "error.validation.unsupported-currency")
                        .andExpect { jsonPath("$.errors[0].detail") { value("The currency is not supported.") } }
                }
            }
        }

        given("a structurally valid but unsupported currency and an invalid path") {
            val body = """{"settlementCurrency":"ZZZ"}"""

            `when`("the caller supplies a supported strong Group validator") {
                val response = requestCurrency("/groups/not-a-group", body, INITIAL_GROUP_TAG)

                then("intrinsic validation reports the currency before the invalid path") {
                    response.expectProblem(422, "invalid-group")
                        .expectFieldError("#/settlementCurrency", "error.validation.unsupported-currency")
                        .andExpect { jsonPath("$.errors[0].detail") { value("The currency is not supported.") } }
                }
            }
        }

        given("valid change inputs and the initial Group validator") {
            val body = """{"settlementCurrency":"EUR"}"""

            withData(nameFn = { it.key }, invalidIdentifiers().entries) { (_, path) ->
                requestCurrency("/groups/$path", body, INITIAL_GROUP_TAG).expectGroupNotFound()
            }

            `when`("the addressed Group does not exist") {
                val response = requestCurrency("/groups/${UUID.randomUUID()}", body, INITIAL_GROUP_TAG)

                then("the revision alone does not address a Group") {
                    response.expectGroupNotFound()
                }
            }
        }

        given("two Groups at the same revision") {
            val first = establishWeekendTrip()
            val second = establishWeekendTrip()
            val firstLocation = first.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val secondLocation = second.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val firstTag = getCurrentTag(firstLocation)
            val secondTag = getCurrentTag(secondLocation)

            `when`("a caller changes the second Group using the shared validator") {
                changeCurrency(secondLocation, firstTag, "EUR")

                then("only the Group addressed by the URL changes and its old validator becomes stale") {
                    firstTag shouldBe secondTag
                    mvc.get(firstLocation)
                        .expectInitialGroupTag()
                        .expectGroupSnapshot(first.groupId(), "Weekend trip", "PLN")
                    mvc.get(secondLocation)
                        .andExpect { header { string(HttpHeaders.ETAG, "\"g1.2\"") } }
                        .expectGroupSnapshot(second.groupId(), "Weekend trip", "EUR")
                    requestCurrency(secondLocation, """{"settlementCurrency":"CHF"}""", firstTag)
                        .expectProblem(412, "group-version-mismatch")
                }
            }
        }

        given("an established Group and its current validator") {
            val creation = establishWeekendTrip()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val tag = getCurrentTag(location)

            `when`("the Group is requested with the current validator") {
                val response = mvc.get(location) {
                    header(HttpHeaders.IF_NONE_MATCH, tag)
                }

                then("the response is not modified and contains the ETag but no body") {
                    response.expectNotModified(tag)
                }
            }
        }

        given("an established Group and a list containing a weak form of its current validator") {
            val creation = establishWeekendTrip()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val tag = getCurrentTag(location)
            val tagList = "\"another\", W/$tag"

            `when`("the Group is requested with that list of validators") {
                val response = mvc.get(location) {
                    header(HttpHeaders.IF_NONE_MATCH, tagList)
                }

                then("the weak match yields a not-modified response with the strong ETag and no body") {
                    response.expectNotModified(tag)
                }
            }
        }

        given("an established Group and a nonmatching validator") {
            val creation = establishWeekendTrip()
            val groupId = creation.groupId()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val tag = getCurrentTag(location)
            val validator = "\"another\""

            `when`("the Group is requested with the nonmatching validator") {
                val response = mvc.get(location) {
                    header(HttpHeaders.IF_NONE_MATCH, validator)
                }

                then("the current representation and its validator are returned") {
                    response.andExpect {
                        status { isOk() }
                        header { string(HttpHeaders.ETAG, tag) }
                    }
                        .expectPrivateRevalidation()
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
                }
            }
        }

        given("a valid identifier with no matching Group") {
            val groupId = UUID.randomUUID()

            `when`("the Group is requested without a validator") {
                val response = mvc.get("/groups/$groupId") {
                    locale(Locale.ENGLISH)
                }

                then("a not-found problem is returned") {
                    response.expectGroupNotFound()
                }
            }
        }

        given("a valid identifier with no matching Group and a wildcard validator") {
            val groupId = UUID.randomUUID()

            `when`("the Group is requested conditionally") {
                val response = mvc.get("/groups/$groupId") {
                    header(HttpHeaders.IF_NONE_MATCH, "*")
                    locale(Locale.ENGLISH)
                }

                then("a not-found problem is still returned") {
                    response.expectGroupNotFound()
                }
            }
        }

        for ((description, id) in invalidIdentifiers()) {
            given("an invalid Group identifier: $description") {
                `when`("the Group is requested with a wildcard validator") {
                    val response = mvc.get("/groups/$id") {
                        header(HttpHeaders.IF_NONE_MATCH, "*")
                        locale(Locale.ENGLISH)
                    }

                    then("the invalid path identifier yields a not-found problem for $description") {
                        response.expectGroupNotFound()
                    }
                }
            }
        }
    }

    private fun establishWeekendTrip(): MockHttpServletResponse = createGroup(WEEKEND_TRIP_BODY)

    private fun createGroup(body: String): MockHttpServletResponse = mvc.post("/groups") {
        contentType = MediaType.APPLICATION_JSON
        content = body
    }
        .andExpect { status { isCreated() } }
        .andReturn().response

    private fun readGroup(location: String): MockHttpServletResponse = mvc.get(location)
        .andExpect { status { isOk() } }
        .andReturn().response

    private fun requestCurrency(location: String, body: String, vararg tags: String): ResultActionsDsl =
        mvc.patch("$location/currency") {
            contentType = MediaType.APPLICATION_JSON
            content = body
            if (tags.isNotEmpty()) header(HttpHeaders.IF_MATCH, *tags)
            locale(Locale.ENGLISH)
        }

    private fun changeCurrency(location: String, etag: String, currency: String) {
        requestCurrency(location, """{"settlementCurrency":"$currency"}""", etag).andExpect {
            status { isNoContent() }
            content { bytes(byteArrayOf()) }
            header { doesNotExist(HttpHeaders.ETAG) }
        }
    }

    private fun getCurrentTag(location: String): String = readGroup(location)
        .getHeader(HttpHeaders.ETAG).shouldNotBeNull()

    private fun ResultActionsDsl.expectNotModified(currentTag: String): ResultActionsDsl = andExpect {
        status { isNotModified() }
        header { string(HttpHeaders.ETAG, currentTag) }
        content { string("") }
    }.expectPrivateRevalidation()

    private fun ResultActionsDsl.expectGroupNotFound(): ResultActionsDsl = expectProblem(404, "group-not-found")
        .expectPrivateRevalidation()
        .andExpect {
            jsonPath("$.detail") { value("The Group was not found.") }
            jsonPath("$.errors") { doesNotExist() }
        }
}

private fun invalidIdentifiers() = mapOf(
    "not a UUID" to "not-a-group",
    "abbreviated UUID" to "1-2-3-4-5",
    "uppercase UUID" to "12345678-9ABC-DEF0-1234-56789ABCDEF0",
)
