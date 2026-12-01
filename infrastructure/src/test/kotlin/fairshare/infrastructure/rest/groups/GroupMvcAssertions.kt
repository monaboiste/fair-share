package fairshare.infrastructure.rest.groups

import org.hamcrest.Matchers.containsString
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.util.JsonPathExpectationsHelper
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import java.util.Locale
import kotlin.io.encoding.Base64

internal const val WEEKEND_TRIP_BODY = """{"displayName":"Weekend trip","settlementCurrency":"PLN"}"""

internal fun MockMvc.postGroup(body: String, locale: Locale = Locale.ENGLISH): ResultActions = perform(
    post("/groups")
        .header(HttpHeaders.HOST, "untrusted.example.org")
        .locale(locale)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body),
)

internal fun MockHttpServletResponse.groupId(): String =
    JsonPathExpectationsHelper("$.groupId").evaluateJsonPath(contentAsString, String::class.java)

internal fun ResultActions.expectGroupSnapshot(
    groupId: String,
    displayName: String,
    settlementCurrency: String,
): ResultActions = andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
    .andExpect(jsonPath("$.groupId").value(groupId))
    .andExpect(jsonPath("$.displayName").value(displayName))
    .andExpect(jsonPath("$.settlementCurrency").value(settlementCurrency))
    .andExpect(jsonPath("$.participants").isArray())
    .andExpect(jsonPath("$.participants").isEmpty())
    .andExpect(jsonPath("$.revision").doesNotExist())

internal fun ResultActions.expectInitialGroupTag(groupId: String): ResultActions {
    val encodedId = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(groupId.encodeToByteArray())
    return andExpect(header().string(HttpHeaders.ETAG, "\"g1.$encodedId.1\""))
}

internal fun ResultActions.expectPrivateRevalidation(): ResultActions =
    andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
