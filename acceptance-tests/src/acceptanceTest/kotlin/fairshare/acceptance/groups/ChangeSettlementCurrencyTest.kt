package fairshare.acceptance.groups

import fairshare.acceptance.client.CreateGroupRequest
import fairshare.acceptance.client.FairShareApiClient
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class ChangeSettlementCurrencyTest :
    BehaviorSpec({
        val fairShare = FairShareApiClient()
        afterSpec { fairShare.close() }

        given("two organizers have read the Group for their weekend trip") {
            val created = fairShare.createGroup(CreateGroupRequest("Weekend trip", "PLN"))
            val location = created.location.shouldNotBeNull()
            val first = fairShare.getGroup(location).etag.shouldNotBeNull()
            val second = fairShare.getGroup(location).etag.shouldNotBeNull()

            `when`("one changes the Settlement currency while the other still has the old revision") {
                val changed = fairShare.changeSettlementCurrency(location, first, "EUR")
                val stale = fairShare.changeSettlementCurrency(location, second, "CHF")

                then("the second organizer must inspect the change and explicitly resubmit") {
                    withClue(changed.rawBody) { changed.statusCode shouldBe 204 }
                    changed.etag.shouldBeNull()
                    withClue(stale.rawBody) { stale.statusCode shouldBe 412 }

                    val refreshed = fairShare.getGroup(location)
                    refreshed.body.shouldNotBeNull().settlementCurrency shouldBe "EUR"

                    val freshTag = refreshed.etag.shouldNotBeNull()
                    freshTag shouldNotBe second

                    val resubmitted = fairShare.changeSettlementCurrency(location, freshTag, "CHF")
                    withClue(resubmitted.rawBody) { resubmitted.statusCode shouldBe 204 }
                    resubmitted.etag.shouldBeNull()

                    val committed = fairShare.getGroup(location)
                    committed.body.shouldNotBeNull().settlementCurrency shouldBe "CHF"
                    committed.etag.shouldNotBeNull() shouldNotBe freshTag
                }
            }
        }
    })
