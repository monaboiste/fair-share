package fairshare.infrastructure.rest.groups

import org.hamcrest.Matchers.containsString
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl
import kotlin.io.encoding.Base64

internal fun ResultActionsDsl.expectGroupSnapshot(
    groupId: String,
    displayName: String,
    settlementCurrency: String,
): ResultActionsDsl = andExpect {
    content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
    jsonPath("$.groupId") { value(groupId) }
    jsonPath("$.displayName") { value(displayName) }
    jsonPath("$.settlementCurrency") { value(settlementCurrency) }
    jsonPath("$.participants") {
        isArray()
        isEmpty()
    }
    jsonPath("$.revision") { doesNotExist() }
    jsonPath("$.settlementCurrencyLocked") { doesNotExist() }
}

internal fun ResultActionsDsl.expectInitialGroupTag(groupId: String): ResultActionsDsl = andExpect {
    header { string(HttpHeaders.ETAG, initialGroupTag(groupId)) }
}

internal fun initialGroupTag(groupId: String, version: String = "g2"): String {
    val encodedId = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(groupId.encodeToByteArray())
    return "\"$version.$encodedId.1\""
}

internal fun ResultActionsDsl.expectPrivateRevalidation(): ResultActionsDsl = andExpect {
    header {
        string(HttpHeaders.CACHE_CONTROL, containsString("private"))
        string(HttpHeaders.CACHE_CONTROL, containsString("no-cache"))
    }
}
