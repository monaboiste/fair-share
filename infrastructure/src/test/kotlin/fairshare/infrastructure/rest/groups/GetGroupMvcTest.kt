package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupRevision
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.types.shouldBeTypeOf
import org.hamcrest.Matchers.containsString
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.http.HttpHeaders
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.mockito.Mockito.`when` as whenever

@WebMvcTest(
    controllers = [GetGroupController::class],
    properties = ["fair-share.rest.problem-origin=https://docs.example.org"],
)
@ContextConfiguration(classes = [RestMvcTestConfiguration::class, GetGroupController::class])
@ApplyExtension(SpringExtension::class)
class GetGroupMvcTest : ExpectSpec() {
    @Autowired
    private lateinit var mvc: MockMvc

    @MockitoBean
    private lateinit var getGroup: GetGroup

    init {
        val groupId = snapshot.groupId
        val tag = GroupTagCodec.encode(groupId, snapshot.revision)

        expect("retrieval returns a committed snapshot and a private revalidatable validator") {
            whenever(getGroup(groupId)).thenReturn(snapshot)

            mvc.perform(get("/groups/$GROUP_ID"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, tag))
                .expectPrivateRevalidation()
                .expectGroupSnapshot(snapshot)

            verify(getGroup).invoke(groupId)
        }

        expect("a current validator in a weak comparison list returns 304 after loading the snapshot") {
            whenever(getGroup(groupId)).thenReturn(snapshot)

            mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, "\"another\", W/$tag"))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, tag))
                .expectPrivateRevalidation()
                .andExpect(content().string(""))

            verify(getGroup).invoke(groupId)
        }

        expect("a stale validator returns the current snapshot and its new validator") {
            val current = snapshot.copy(settlementCurrency = Currency.of("EUR"), revision = GroupRevision(2))
            whenever(getGroup(groupId)).thenReturn(current)

            mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, tag))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, GroupTagCodec.encode(groupId, current.revision)))
                .expectGroupSnapshot(current)
        }

        expect("a malformed or noncanonical path identifier is not queried") {
            for (id in listOf("not-a-group", "1-2-3-4-5", GROUP_ID.uppercase())) {
                mvc.perform(get("/groups/$id").header(HttpHeaders.IF_NONE_MATCH, "*"))
                    .andExpect { it.resolvedException.shouldBeTypeOf<MethodArgumentTypeMismatchException>() }
                    .expectGroupNotFound()
            }
            verifyNoInteractions(getGroup)
        }

        expect("a previous validator cannot conceal a missing Group") {
            whenever(getGroup(groupId)).thenThrow(GroupNotFoundException(groupId))

            mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, tag))
                .expectGroupNotFound()
        }

        expect("a previous validator cannot conceal a persisted-value failure or expose its diagnostics") {
            whenever(getGroup(groupId)).thenThrow(
                InvalidInputException(ValidationErrorCode.UNSUPPORTED_CURRENCY, "Private persisted-value diagnostics"),
            )

            mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, tag))
                .expectSafeInternalError()
        }

        expect("an IllegalArgumentException from the query is not a path error") {
            whenever(getGroup(groupId)).thenThrow(IllegalArgumentException("Private query diagnostics"))

            mvc.perform(get("/groups/$GROUP_ID")).expectSafeInternalError()
        }
    }

    private fun ResultActions.expectGroupNotFound(): ResultActions = expectProblem(404, "group-not-found")
        .expectPrivateRevalidation()
        .andExpect(jsonPath("$.detail").value("The Group was not found."))
        .andExpect(jsonPath("$.errors").doesNotExist())

    private fun ResultActions.expectPrivateRevalidation(): ResultActions =
        andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
}
