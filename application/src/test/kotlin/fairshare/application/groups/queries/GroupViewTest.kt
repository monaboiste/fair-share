package fairshare.application.groups.queries

import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec

class GroupViewTest :
    ExpectSpec({
        expect("a Group view cannot represent a stream that has not been created") {
            shouldThrow<IllegalArgumentException> {
                GroupView(
                    GroupId("00000000-0000-0000-0000-000000000001"),
                    DisplayName("Weekend trip"),
                    Currency.of("PLN"),
                    StreamRevision.INITIAL,
                )
            }
        }
    })
