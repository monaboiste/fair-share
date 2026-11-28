package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupRevision
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.matchesPattern
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.TransactionSystemException
import java.util.Locale

@SpringBootTest(
    classes = [GroupMvcTestConfiguration::class],
    properties = ["fair-share.rest.problem-origin=https://docs.example.org"],
)
@AutoConfigureMockMvc
@ApplyExtension(SpringExtension::class)
class GroupMvcTest : BehaviorSpec() {
    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var fixture: GroupMvcFixture

    init {
        beforeEach { fixture.reset() }

        given("a caller creating a Group without credentials or a precondition") {
            `when`("the caller follows the creation Location") {
                then("the committed Group and its strong validator are returned by both requests") {
                    val created = createGroup()
                        .andExpect(status().isCreated())
                        .andExpect(header().string(HttpHeaders.LOCATION, "/groups/$GROUP_ID"))
                        .andExpect(header().string(HttpHeaders.ETAG, matchesPattern("\"[^\"]+\"")))
                        .expectGroupSnapshot()
                        .andReturn().response

                    mvc.perform(get(checkNotNull(created.getHeader(HttpHeaders.LOCATION))))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.ETAG, checkNotNull(created.getHeader(HttpHeaders.ETAG))))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
                        .expectGroupSnapshot()
                }
            }

            `when`("the application is served under a context path") {
                then("the creation Location preserves the prefix without using the request Host") {
                    val created = mvc.perform(
                        post("/fair-share/groups")
                            .contextPath("/fair-share")
                            .header(HttpHeaders.HOST, "untrusted.example.org")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_BODY),
                    )
                        .andExpect(status().isCreated())
                        .andExpect(header().string(HttpHeaders.LOCATION, "/fair-share/groups/$GROUP_ID"))
                        .andReturn().response
                    val location = checkNotNull(created.getHeader(HttpHeaders.LOCATION))
                    mvc.perform(get(location).contextPath("/fair-share")).andExpect(status().isOk())
                }
            }

            `when`("a fresh Group read confirms a validator from a previous response") {
                then("standard weak and list matching returns a private 304 without a body") {
                    val tag = createdTag()

                    mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, "\"another\", W/$tag"))
                        .andExpect(status().isNotModified())
                        .andExpect(header().string(HttpHeaders.ETAG, tag))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
                        .andExpect(content().string(""))

                    fixture.reads shouldBe 1
                }
            }

            `when`("the current checked snapshot differs from the previous response") {
                then("a stale validator returns the new snapshot and validator rather than 304") {
                    val tag = createdTag()
                    val saved = checkNotNull(fixture.saved)
                    fixture.saved = saved.copy(
                        view = saved.view.copy(settlementCurrency = Currency.of("EUR")),
                        revision = GroupRevision(2),
                    )

                    val current = mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, tag))
                        .andExpect(status().isOk())
                        .expectGroupSnapshot("EUR")
                        .andReturn().response

                    checkNotNull(current.getHeader(HttpHeaders.ETAG)) shouldNotBe tag
                    fixture.reads shouldBe 1
                }
            }
        }

        given("a Group creation request that does not satisfy the wire contract") {
            `when`("a field is missing, explicitly null, of the wrong JSON type, or unsupported") {
                then("the localized structural Problem identifies the field or its containing object") {
                    val validName = "\"displayName\":\"Weekend trip\""
                    val validCurrency = "\"settlementCurrency\":\"PLN\""
                    val required = "error.validation.required-field"
                    val invalidType = "error.validation.invalid-type"
                    val cases = listOf(
                        Triple("{$validName}", "#", required),
                        Triple("{$validCurrency}", "#", required),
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
                        createGroup(body)
                            .expectProblem(400, "invalid-request")
                            .expectFieldError(pointer, code)
                    }
                    fixture.appendAttempts shouldBe 0
                }
            }

            `when`("a document is malformed, repeated, or not a single JSON object") {
                then("creation fails as an invalid request before any write") {
                    val bodies = listOf(
                        "",
                        "null",
                        "{",
                        "[]",
                        """{"displayName":"First","displayName":"Second","settlementCurrency":"PLN"}""",
                        "$VALID_BODY {}",
                    )

                    for (body in bodies) {
                        createGroup(body).expectProblem(400, "invalid-request")
                    }
                    fixture.appendAttempts shouldBe 0
                }
            }

            `when`("a Group name contains a well-formed supplementary Unicode character") {
                then("creation preserves the character unchanged") {
                    createGroup("""{"displayName":"Trip \uD83D\uDE80","settlementCurrency":"PLN"}""")
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.displayName").value("Trip 🚀"))
                }
            }

            `when`("well-formed strings do not satisfy intrinsic Group input rules") {
                then("the invalid Group Problem exposes stable field codes and safe localized details") {
                    createGroup("""{"displayName":" ","settlementCurrency":"PLN"}""")
                        .expectProblem(422, "invalid-group")
                        .expectFieldError("#/displayName", "error.validation.blank-display-name")
                        .andExpect(jsonPath("$.errors[0].detail").value("The display name must not be blank."))

                    createGroup(
                        """{"displayName":"Weekend trip","settlementCurrency":"private rejected input"}""",
                        Locale.CANADA_FRENCH,
                    )
                        .expectProblem(422, "invalid-group")
                        .expectFieldError("#/settlementCurrency", "error.validation.unsupported-currency")
                        .andExpect(jsonPath("$.errors[0].detail").value("La devise n’est pas prise en charge."))

                    fixture.appendAttempts shouldBe 0
                }
            }
        }

        given("a caller revalidating a Group that cannot be read") {
            `when`("the path identifier is not canonical") {
                then("the Group is not found without consulting the query") {
                    for (id in listOf("not-a-group", "1-2-3-4-5", "12345678-9ABC-DEF0-1234-56789ABCDEF0")) {
                        mvc.perform(get("/groups/$id").header(HttpHeaders.IF_NONE_MATCH, "*"))
                            .expectGroupNotFound()
                    }
                    fixture.reads shouldBe 0
                }
            }

            `when`("the addressed Group is absent") {
                then("the previously issued validator cannot replace the not-found Problem") {
                    val tag = createdTag()
                    fixture.saved = null

                    mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, tag))
                        .expectGroupNotFound()

                    fixture.reads shouldBe 1
                }
            }

            `when`("the checked view fails instead of yielding the previous revision") {
                then("a matching old validator cannot conceal an internal failure or expose diagnostics") {
                    val tag = createdTag()
                    fixture.readFailure = InvalidInputException(
                        ValidationErrorCode.UNSUPPORTED_CURRENCY,
                        "Private persisted-value diagnostics",
                    )

                    mvc.perform(get("/groups/$GROUP_ID").header(HttpHeaders.IF_NONE_MATCH, tag))
                        .expectSafeInternalError()

                    fixture.reads shouldBe 1
                }
            }
        }

        given("a write failure with an uncertain outcome") {
            then("the response is the safe internal Problem and the write is not retried") {
                fixture.commitFailure = TransactionSystemException("Private commit diagnostics")

                createGroup().expectSafeInternalError()
                    .andExpect(header().doesNotExist(HttpHeaders.LOCATION))

                fixture.appendAttempts shouldBe 1
            }
        }

        given("the public documentation for the Group problems") {
            then("it describes client errors and tells callers to inspect state without automatic retry after a 500") {
                mvc.perform(get("/problems/group-not-found"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_MARKDOWN_VALUE))
                    .andExpect(content().string(containsString("Group Not Found (404)")))

                mvc.perform(get("/problems/invalid-group"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_MARKDOWN_VALUE))
                    .andExpect(content().string(containsString("Invalid Group (422)")))

                mvc.perform(get("/problems/internal-error"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("does not guarantee rollback")))
                    .andExpect(content().string(containsString("Never automatically retry a write")))
            }
        }
    }

    private fun createGroup(body: String = VALID_BODY, locale: Locale = Locale.ENGLISH): ResultActions = mvc.perform(
        post("/groups")
            .header(HttpHeaders.HOST, "untrusted.example.org")
            .locale(locale)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body),
    )

    private fun createdTag(): String =
        checkNotNull(createGroup().andExpect(status().isCreated()).andReturn().response.getHeader(HttpHeaders.ETAG))

    private fun ResultActions.expectGroupSnapshot(currency: String = "PLN"): ResultActions =
        andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.groupId").value(GROUP_ID))
            .andExpect(jsonPath("$.displayName").value("Weekend trip"))
            .andExpect(jsonPath("$.settlementCurrency").value(currency))
            .andExpect(jsonPath("$.participants").isArray())
            .andExpect(jsonPath("$.participants").isEmpty())
            .andExpect(jsonPath("$.settlementCurrencyLocked").doesNotExist())
            .andExpect(jsonPath("$.revision").doesNotExist())

    private fun ResultActions.expectGroupNotFound(): ResultActions = expectProblem(404, "group-not-found")
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
        .andExpect(jsonPath("$.detail").value("The Group was not found."))
        .andExpect(jsonPath("$.errors").doesNotExist())

    private fun ResultActions.expectSafeInternalError(): ResultActions = expectProblem(500, "internal-error")
        .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
        .andExpect(jsonPath("$.errors").doesNotExist())
        .andExpect(header().doesNotExist(HttpHeaders.ETAG))

    private fun ResultActions.expectProblem(statusCode: Int, slug: String): ResultActions =
        andExpect(status().`is`(statusCode))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(statusCode))
            .andExpect(jsonPath("$.type").value("https://docs.example.org/problems/$slug"))
            .andExpect(jsonPath("$.code").doesNotExist())

    private fun ResultActions.expectFieldError(pointer: String, code: String): ResultActions =
        andExpect(jsonPath("$.errors[0].pointer").value(pointer))
            .andExpect(jsonPath("$.errors[0].code").value(code))
            .andExpect(jsonPath("$.errors[0].detail").isNotEmpty())

    private companion object {
        const val VALID_BODY = """{"displayName":"Weekend trip","settlementCurrency":"PLN"}"""
    }
}
