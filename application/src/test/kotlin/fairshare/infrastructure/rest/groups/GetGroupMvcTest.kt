package fairshare.infrastructure.rest.groups

import fairshare.config.GroupConfiguration.EstablishGroupConfig
import fairshare.config.GroupConfiguration.GetGroupConfig
import fairshare.infrastructure.persistence.PersistenceConfiguration
import fairshare.infrastructure.persistence.PersistenceTestConfiguration
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import fairshare.infrastructure.rest.error.expectProblem
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.BehaviorSpec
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
import org.springframework.test.web.servlet.post
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID

@WebMvcTest(
    controllers = [CreateGroupController::class, GetGroupController::class],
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
        RestMvcTestConfiguration::class,
        EstablishGroupConfig::class,
        GetGroupConfig::class,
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
                        .expectInitialGroupTag(groupId)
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

        given("an established Group and the legacy validator for the same revision") {
            val creation = establishWeekendTrip()
            val groupId = creation.groupId()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val legacyTag = initialGroupTag(groupId, version = "g1")

            `when`("the Group is requested with the legacy validator") {
                val response = mvc.get(location) {
                    header(HttpHeaders.IF_NONE_MATCH, legacyTag)
                }

                then("the current representation is returned with its new validator") {
                    response.andExpect { status { isOk() } }
                        .expectInitialGroupTag(groupId)
                        .expectPrivateRevalidation()
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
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

    private fun getCurrentTag(location: String): String = mvc.get(location)
        .andExpect { status { isOk() } }
        .andReturn().response.getHeader(HttpHeaders.ETAG).shouldNotBeNull()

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
