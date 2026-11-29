package fairshare.infrastructure.rest.groups

import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

internal const val GROUP_ID = "12345678-9abc-def0-1234-56789abcdef0"
internal val snapshot =
    GroupResult(GroupId(GROUP_ID), DisplayName("Weekend trip"), Currency.of("PLN"), GroupRevision(1))

internal fun ResultActions.expectGroupSnapshot(expected: GroupResult): ResultActions =
    andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.groupId").value(expected.groupId.value))
        .andExpect(jsonPath("$.displayName").value(expected.displayName.value))
        .andExpect(jsonPath("$.settlementCurrency").value(expected.settlementCurrency.code))
        .andExpect(jsonPath("$.participants").isArray())
        .andExpect(jsonPath("$.participants").isEmpty())
        .andExpect(jsonPath("$.settlementCurrencyLocked").doesNotExist())
        .andExpect(jsonPath("$.revision").doesNotExist())

internal fun ResultActions.expectSafeInternalError(detail: String = "An unexpected error occurred."): ResultActions =
    expectProblem(500, "internal-error")
        .andExpect(jsonPath("$.title").value("Internal server error"))
        .andExpect(jsonPath("$.detail").value(detail))
        .andExpect(jsonPath("$.errors").doesNotExist())
        .andExpect(header().doesNotExist(HttpHeaders.ETAG))

internal fun ResultActions.expectProblem(statusCode: Int, slug: String): ResultActions =
    andExpect(status().`is`(statusCode))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(statusCode))
        .andExpect(jsonPath("$.type").value("https://docs.example.org/problems/$slug"))
        .andExpect(jsonPath("$.code").doesNotExist())
