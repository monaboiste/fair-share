package fairshare.infrastructure.rest.config

import fairshare.domain.groups.GroupId
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import org.springframework.format.support.FormattingConversionService

class RestConversionConfigurationTest :
    ExpectSpec({
        expect("REST explicitly registers conversion from path text to a Group ID") {
            val service = FormattingConversionService()
            val id = "12345678-9abc-def0-1234-56789abcdef0"

            RestConversionConfiguration().addFormatters(service)

            service.convert(id, GroupId::class.java) shouldBe GroupId(id)
        }
    })
