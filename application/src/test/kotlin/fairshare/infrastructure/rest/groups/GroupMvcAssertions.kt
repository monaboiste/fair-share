package fairshare.infrastructure.rest.groups

import org.hamcrest.Matchers.containsString
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl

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

internal const val INITIAL_GROUP_TAG = "\"g1.1\""

internal fun ResultActionsDsl.expectInitialGroupTag(): ResultActionsDsl = andExpect {
    header { string(HttpHeaders.ETAG, INITIAL_GROUP_TAG) }
}

internal fun ResultActionsDsl.expectPrivateRevalidation(): ResultActionsDsl = andExpect {
    header {
        string(HttpHeaders.CACHE_CONTROL, containsString("private"))
        string(HttpHeaders.CACHE_CONTROL, containsString("no-cache"))
    }
}
