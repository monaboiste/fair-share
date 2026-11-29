package fairshare.infrastructure.rest.groups.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec

class CreateGroupRequestTest :
    ExpectSpec({
        expect("a request without a display name cannot be mapped to a command") {
            shouldThrow<IllegalStateException> { CreateGroupRequest(settlementCurrency = "PLN").toCommand() }
        }

        expect("a request without a settlement currency cannot be mapped to a command") {
            shouldThrow<IllegalStateException> { CreateGroupRequest(displayName = "Weekend trip").toCommand() }
        }
    })
