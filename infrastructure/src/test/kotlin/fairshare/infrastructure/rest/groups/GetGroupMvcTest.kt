package fairshare.infrastructure.rest.groups

import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.EstablishGroupCommand
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import fairshare.infrastructure.rest.config.GroupApplicationTestConfiguration
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import fairshare.infrastructure.rest.error.expectProblem
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.types.shouldBeTypeOf
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

@GroupMvcTest
@ContextConfiguration(
    classes = [
        RestMvcTestConfiguration::class,
        GroupApplicationTestConfiguration::class,
        GetGroupController::class,
    ],
)
@ApplyExtension(SpringExtension::class)
class GetGroupMvcTest : BehaviorSpec() {
    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var establishGroup: EstablishGroup

    init {
        given("an established Group") {
            `when`("the Group is requested without a validator") {
                then("the committed representation is private and revalidatable") {
                    val groupId = establishWeekendTrip()

                    mvc.perform(get("/groups/${groupId.value}"))
                        .andExpect(status().isOk())
                        .expectInitialGroupTag(groupId)
                        .expectPrivateRevalidation()
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
                }
            }

            `when`("a conditional request includes the current validator") {
                then("the Group is not modified and the response has no body") {
                    val groupId = establishWeekendTrip()
                    val tag = currentTag(groupId)

                    expectNotModified(groupId, ifNoneMatch = tag, currentTag = tag)
                }

                then("a weak match in a list of validators also returns no body") {
                    val groupId = establishWeekendTrip()
                    val tag = currentTag(groupId)

                    expectNotModified(groupId, ifNoneMatch = "\"another\", W/$tag", currentTag = tag)
                }
            }

            `when`("the validator does not match the current Group") {
                then("the current representation and its validator are returned") {
                    val groupId = establishWeekendTrip()
                    val tag = currentTag(groupId)

                    mvc.perform(get("/groups/${groupId.value}").header(HttpHeaders.IF_NONE_MATCH, "\"another\""))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.ETAG, tag))
                        .expectPrivateRevalidation()
                        .expectGroupSnapshot(groupId, "Weekend trip", "PLN")
                }
            }
        }

        given("a valid Group identifier with no committed view") {
            `when`("the Group is requested") {
                then("a not-found problem is returned") {
                    val groupId = GroupId.random()

                    mvc.perform(get("/groups/${groupId.value}")).expectGroupNotFound()
                }

                then("a conditional request still receives a not-found problem") {
                    val groupId = GroupId.random()

                    mvc.perform(get("/groups/${groupId.value}").header(HttpHeaders.IF_NONE_MATCH, "*"))
                        .expectGroupNotFound()
                }
            }
        }

        given("an invalid Group identifier") {
            `when`("the Group is requested") {
                val identifiers = mapOf(
                    "not a UUID" to "not-a-group",
                    "abbreviated UUID" to "1-2-3-4-5",
                    "uppercase UUID" to "12345678-9ABC-DEF0-1234-56789ABCDEF0",
                )
                for ((description, id) in identifiers) {
                    then("the path conversion fails with a not-found problem for $description") {
                        mvc.perform(get("/groups/$id").header(HttpHeaders.IF_NONE_MATCH, "*"))
                            .andExpect { it.resolvedException.shouldBeTypeOf<MethodArgumentTypeMismatchException>() }
                            .expectGroupNotFound()
                    }
                }
            }
        }
    }

    private fun establishWeekendTrip(): GroupId =
        establishGroup(EstablishGroupCommand(DisplayName("Weekend trip"), Currency.of("PLN"))).groupId

    private fun currentTag(groupId: GroupId): String = mvc.perform(get("/groups/${groupId.value}"))
        .andExpect(status().isOk())
        .andReturn().response.getHeader(HttpHeaders.ETAG).shouldNotBeNull()

    private fun expectNotModified(groupId: GroupId, ifNoneMatch: String, currentTag: String) {
        mvc.perform(get("/groups/${groupId.value}").header(HttpHeaders.IF_NONE_MATCH, ifNoneMatch))
            .andExpect(status().isNotModified())
            .andExpect(header().string(HttpHeaders.ETAG, currentTag))
            .expectPrivateRevalidation()
            .andExpect(content().string(""))
    }

    private fun ResultActions.expectGroupNotFound(): ResultActions = expectProblem(404, "group-not-found")
        .expectPrivateRevalidation()
        .andExpect(jsonPath("$.detail").value("The Group was not found."))
        .andExpect(jsonPath("$.errors").doesNotExist())
}
