package fairshare.infrastructure.rest.error

import io.kotest.core.spec.style.ExpectSpec
import org.hamcrest.Matchers.startsWith
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class ProblemDocumentationMvcTest :
    ExpectSpec({
        val pages = mapOf(
            "invalid-request" to "# Invalid Request (400)",
            "group-not-found" to "# Group Not Found (404)",
            "group-version-mismatch" to "# Group Version Mismatch (412)",
            "precondition-required" to "# Precondition Required (428)",
            "invalid-group" to "# Invalid Group (422)",
            "internal-error" to "# Internal Server Error (500)",
        )

        pages.forEach { (slug, heading) ->
            expect("the $slug problem type links to its Markdown documentation") {
                val mvc = MockMvcBuilders.standaloneSetup(ProblemDocumentationController()).build()

                mvc.perform(get("/problems/$slug").accept(MediaType.TEXT_MARKDOWN))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_MARKDOWN))
                    .andExpect(content().string(startsWith(heading)))
            }
        }
    })
