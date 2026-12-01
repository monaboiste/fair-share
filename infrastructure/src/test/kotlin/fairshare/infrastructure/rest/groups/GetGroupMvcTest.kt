package fairshare.infrastructure.rest.groups

import fairshare.infrastructure.rest.error.expectProblem
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.spring.SpringRootTestExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.UUID

@GroupMvcTest
@TestPropertySource(properties = ["fair-share.test.mvc-context=get-group"])
@ApplyExtension(SpringRootTestExtension::class)
class GetGroupMvcTest : BehaviorSpec() {
    @Autowired
    private lateinit var mvc: MockMvc

    init {
        given("an established Group") {
            val creation = establishWeekendTrip()
            val groupId = creation.groupId()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()

            `when`("the Group is requested without a validator") {
                val response = mvc.perform(get(location))

                then("the committed representation is private and revalidatable") {
                    response.andExpect(status().isOk())
                        .expectInitialGroupTag(groupId)
                        .expectPrivateRevalidation()
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
                }
            }
        }

        given("an established Group and its current validator") {
            val creation = establishWeekendTrip()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val tag = creation.getHeader(HttpHeaders.ETAG).shouldNotBeNull()

            `when`("the Group is requested with the current validator") {
                val response = mvc.perform(get(location).header(HttpHeaders.IF_NONE_MATCH, tag))

                then("the response is not modified and contains the ETag but no body") {
                    response.expectNotModified(tag)
                }
            }
        }

        given("an established Group and a list containing a weak form of its current validator") {
            val creation = establishWeekendTrip()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val tag = creation.getHeader(HttpHeaders.ETAG).shouldNotBeNull()
            val tagList = "\"another\", W/$tag"

            `when`("the Group is requested with that list of validators") {
                val response = mvc.perform(get(location).header(HttpHeaders.IF_NONE_MATCH, tagList))

                then("the weak match yields a not-modified response with the strong ETag and no body") {
                    response.expectNotModified(tag)
                }
            }
        }

        given("an established Group and a nonmatching validator") {
            val creation = establishWeekendTrip()
            val groupId = creation.groupId()
            val location = creation.getHeader(HttpHeaders.LOCATION).shouldNotBeNull()
            val tag = creation.getHeader(HttpHeaders.ETAG).shouldNotBeNull()
            val validator = "\"another\""

            `when`("the Group is requested with the nonmatching validator") {
                val response = mvc.perform(get(location).header(HttpHeaders.IF_NONE_MATCH, validator))

                then("the current representation and its validator are returned") {
                    response.andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.ETAG, tag))
                        .expectPrivateRevalidation()
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
                }
            }
        }

        given("a valid Group identifier with no committed view") {
            val groupId = UUID.randomUUID()

            `when`("the Group is requested without a validator") {
                val response = mvc.perform(get("/groups/$groupId"))

                then("a not-found problem is returned") {
                    response.expectGroupNotFound()
                }
            }
        }

        given("a valid Group identifier with no committed view and a wildcard validator") {
            val groupId = UUID.randomUUID()

            `when`("the Group is requested conditionally") {
                val response = mvc.perform(get("/groups/$groupId").header(HttpHeaders.IF_NONE_MATCH, "*"))

                then("a not-found problem is still returned") {
                    response.expectGroupNotFound()
                }
            }
        }

        for ((description, id) in invalidIdentifiers()) {
            given("an invalid Group identifier: $description") {
                `when`("the Group is requested with a wildcard validator") {
                    val response = mvc.perform(get("/groups/$id").header(HttpHeaders.IF_NONE_MATCH, "*"))

                    then("the invalid path identifier yields a not-found problem for $description") {
                        response.expectGroupNotFound()
                    }
                }
            }
        }
    }

    private fun establishWeekendTrip(): MockHttpServletResponse = mvc.postGroup(WEEKEND_TRIP_BODY)
        .andExpect(status().isCreated())
        .andReturn().response

    private fun ResultActions.expectNotModified(currentTag: String): ResultActions = andExpect(status().isNotModified())
        .andExpect(header().string(HttpHeaders.ETAG, currentTag))
        .expectPrivateRevalidation()
        .andExpect(content().string(""))

    private fun ResultActions.expectGroupNotFound(): ResultActions = expectProblem(404, "group-not-found")
        .expectPrivateRevalidation()
        .andExpect(jsonPath("$.detail").value("The Group was not found."))
        .andExpect(jsonPath("$.errors").doesNotExist())
}

private fun invalidIdentifiers() = mapOf(
    "not a UUID" to "not-a-group",
    "abbreviated UUID" to "1-2-3-4-5",
    "uppercase UUID" to "12345678-9ABC-DEF0-1234-56789ABCDEF0",
)
