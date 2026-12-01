package fairshare.infrastructure.rest.groups

import fairshare.domain.groups.GroupId
import org.hamcrest.Matchers.containsString
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import kotlin.io.encoding.Base64

internal fun ResultActions.expectGroupSnapshot(
    groupId: GroupId,
    displayName: String,
    settlementCurrency: String,
): ResultActions = andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
    .andExpect(jsonPath("$.groupId").value(groupId.value))
    .andExpect(jsonPath("$.displayName").value(displayName))
    .andExpect(jsonPath("$.settlementCurrency").value(settlementCurrency))
    .andExpect(jsonPath("$.participants").isArray())
    .andExpect(jsonPath("$.participants").isEmpty())
    .andExpect(jsonPath("$.settlementCurrencyLocked").doesNotExist())
    .andExpect(jsonPath("$.revision").doesNotExist())

internal fun ResultActions.expectInitialGroupTag(groupId: GroupId): ResultActions {
    val encodedId = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(groupId.value.encodeToByteArray())
    return andExpect(header().string(HttpHeaders.ETAG, "\"g1.$encodedId.1\""))
}

internal fun ResultActions.expectPrivateRevalidation(): ResultActions =
    andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
