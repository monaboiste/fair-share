package fairshare.acceptance.groups

import fairshare.acceptance.client.CreateGroupRequest
import fairshare.acceptance.client.FairShareApiClient
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.BehaviorSpec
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

            `when`("I create a group for the trip") {
                val created = fairShare.createGroup(group)

                then("The group is created with my preferences") {
                    withClue(created.rawBody) {
                        created.statusCode shouldBe 201
                    }

                    val createdGroup = created.body.shouldNotBeNull()

                    createdGroup.groupId.isNotBlank() shouldBe true
                    createdGroup.displayName shouldBe group.displayName
                    createdGroup.settlementCurrency shouldBe group.settlementCurrency
                    createdGroup.participants shouldBe emptyList()
                }

                then("I can access my newly created group") {
                    val fetched = fairShare.getGroup(
                        created.location.shouldNotBeNull(),
                    )

                    withClue(fetched.rawBody) {
                        fetched.statusCode shouldBe 200
                    }

                    fetched.body.shouldNotBeNull() shouldBe
                        created.body.shouldNotBeNull()

                    fetched.headers.firstValue("ETag").orElse(null) shouldBe
                        created.headers.firstValue("ETag").orElse(null).shouldNotBeNull()
                }
            }
        }
    })
