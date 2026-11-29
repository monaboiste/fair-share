package fairshare.infrastructure.rest.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.commands.groups.CreateGroupCommand
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.groups.DisplayName
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.getBeansWithAnnotation
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.ApplicationContext
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.bind.annotation.RestController
import java.util.Locale
import org.mockito.Mockito.`when` as whenever

@WebMvcTest(
    controllers = [GroupController::class],
    properties = ["fair-share.rest.problem-origin=https://docs.example.org"],
)
@ContextConfiguration(classes = [RestMvcTestConfiguration::class, GroupController::class])
@ApplyExtension(SpringExtension::class)
@MockitoBean(types = [CreateGroup::class, GetGroup::class])
class CreateGroupMvcTest : ExpectSpec() {
    @Autowired
    private lateinit var context: ApplicationContext

    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var createGroup: CreateGroup

    init {

        expect("creation maps the validated command and returns its committed snapshot and Location") {
            val command = CreateGroupCommand(snapshot.displayName, snapshot.settlementCurrency)
            whenever(createGroup(command)).thenReturn(snapshot)

            postGroup()
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "/groups/$GROUP_ID"))
                .andExpect(header().string(HttpHeaders.ETAG, GroupTagCodec.encode(snapshot.groupId, snapshot.revision)))
                .expectGroupSnapshot(snapshot)

            verify(createGroup).invoke(command)
        }

        expect("structural errors identify the field or its containing object with a stable code") {
            val validName = "\"displayName\":\"Weekend trip\""
            val validCurrency = "\"settlementCurrency\":\"PLN\""
            val required = "error.validation.required-field"
            val invalidType = "error.validation.invalid-type"
            val cases = listOf(
                Triple("{$validName}", "#", required),
                Triple("{$validCurrency}", "#", required),
                Triple("{\"displayName\":null,$validCurrency}", "#/displayName", invalidType),
                Triple("{$validName,\"settlementCurrency\":null}", "#/settlementCurrency", invalidType),
                Triple("{\"displayName\":42,$validCurrency}", "#/displayName", invalidType),
                Triple(
                    """{"displayName":"Trip \uD800",$validCurrency}""",
                    "#/displayName",
                    "error.validation.invalid-value",
                ),
                Triple("{$validName,\"settlementCurrency\":false}", "#/settlementCurrency", invalidType),
                Triple(
                    "{$validName,$validCurrency,\"extra\":true}",
                    "#/extra",
                    "error.validation.unsupported-field",
                ),
            )

            for ((body, pointer, code) in cases) {
                postGroup(body)
                    .expectProblem(400, "invalid-request")
                    .expectFieldError(pointer, code)
            }
            verifyNoInteractions(createGroup)
        }

        expect("creation rejects malformed, duplicate or trailing JSON and non-object bodies") {
            val bodies = listOf(
                "",
                "null",
                "{",
                "[]",
                """{"displayName":"First","displayName":"Second","settlementCurrency":"PLN"}""",
                "$VALID_BODY {}",
            )

            for (body in bodies) {
                postGroup(body).expectProblem(400, "invalid-request")
            }
            verifyNoInteractions(createGroup)
        }

        expect("creation preserves a well-formed supplementary Unicode character unchanged") {
            val unicode = snapshot.copy(displayName = DisplayName("Trip 🚀"))
            whenever(
                createGroup(CreateGroupCommand(unicode.displayName, unicode.settlementCurrency)),
            ).thenReturn(unicode)

            postGroup("""{"displayName":"Trip \uD83D\uDE80","settlementCurrency":"PLN"}""")
                .andExpect(status().isCreated())
                .expectGroupSnapshot(unicode)
        }

        expect("invalid caller values are localized field problems, not structural or technical errors") {
            postGroup("""{"displayName":" ","settlementCurrency":"PLN"}""")
                .expectProblem(422, "invalid-group")
                .expectFieldError("#/displayName", "error.validation.blank-display-name")
                .andExpect(jsonPath("$.errors[0].detail").value("The display name must not be blank."))

            postGroup(
                """{"displayName":"Weekend trip","settlementCurrency":"private rejected input"}""",
                Locale.CANADA_FRENCH,
            )
                .expectProblem(422, "invalid-group")
                .expectFieldError("#/settlementCurrency", "error.validation.unsupported-currency")
                .andExpect(jsonPath("$.errors[0].detail").value("La devise n’est pas prise en charge."))

            verifyNoInteractions(createGroup)
        }

        expect("a technical creation failure reports a safe internal error and no Location") {
            val command = CreateGroupCommand(snapshot.displayName, snapshot.settlementCurrency)
            whenever(createGroup(command)).thenThrow(IllegalStateException("Private write diagnostics"))

            postGroup()
                .expectSafeInternalError()
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
        }
    }

    private fun postGroup(body: String = VALID_BODY, locale: Locale = Locale.ENGLISH): ResultActions = mvc.perform(
        post("/groups")
            .header(HttpHeaders.HOST, "untrusted.example.org")
            .locale(locale)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body),
    )

    private fun ResultActions.expectFieldError(pointer: String, code: String): ResultActions =
        andExpect(jsonPath("$.errors[0].pointer").value(pointer))
            .andExpect(jsonPath("$.errors[0].code").value(code))
            .andExpect(jsonPath("$.errors[0].detail").isNotEmpty())

    private companion object {
        const val VALID_BODY = """{"displayName":"Weekend trip","settlementCurrency":"PLN"}"""
    }
}
