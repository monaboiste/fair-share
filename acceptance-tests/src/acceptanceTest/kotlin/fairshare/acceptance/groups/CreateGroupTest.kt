package fairshare.acceptance.groups

import fairshare.acceptance.client.CreateGroupRequest
import fairshare.acceptance.client.FairShareApiClient
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

class CreateGroupTest :
    BehaviorSpec({
        val fairShare = FairShareApiClient()
        afterSpec { fairShare.close() }

        given("I'm planning a weekend trip with shared expenses") {
            val group = CreateGroupRequest(
                displayName = "Weekend trip",
                settlementCurrency = "PLN",
            )

            `when`("I establish a group for the trip") {
                val created = fairShare.createGroup(group)

                then("I receive the group identifier and location") {
                    withClue(created.rawBody) {
                        created.statusCode shouldBe 201
                    }

                    val groupId = created.body.shouldNotBeNull().groupId

                    created.headers.firstValue("Location").orElse(null) shouldBe "/groups/$groupId"
                    created.etag.shouldBeNull()
                }

                then("I can access my newly established group") {
                    val fetched = fairShare.getGroup(
                        created.location.shouldNotBeNull(),
                    )

                    withClue(fetched.rawBody) {
                        fetched.statusCode shouldBe 200
                    }

                    val groupId = created.body.shouldNotBeNull().groupId
                    val view = fetched.body.shouldNotBeNull()

                    view.groupId shouldBe groupId
                    view.displayName shouldBe group.displayName
                    view.settlementCurrency shouldBe group.settlementCurrency
                    view.participants.shouldBeEmpty()

                    fetched.etag.shouldNotBeNull()
                }
            }
        }
    })
