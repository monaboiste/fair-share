package fairshare.infrastructure.rest.groups

import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.util.JsonPathExpectationsHelper

internal fun MockHttpServletResponse.groupId(): String =
    JsonPathExpectationsHelper("$.groupId").evaluateJsonPath(contentAsString, String::class.java)
