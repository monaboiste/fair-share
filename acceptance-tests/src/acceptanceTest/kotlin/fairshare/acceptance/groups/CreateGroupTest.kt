package fairshare.acceptance.groups

import fairshare.acceptance.client.CreateGroupRequest
import fairshare.acceptance.client.FairShareApiClient
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import java.util.Base64
import java.util.UUID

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

                then("I receive the Group identifier and Location but no validator") {
                    withClue(created.rawBody) {
                        created.statusCode shouldBe 201
                    }

                    val groupId = created.body.shouldNotBeNull().groupId
                    UUID.fromString(groupId).toString() shouldBe groupId
                    created.headers.firstValue("Location").orElse(null) shouldBe "/groups/$groupId"
                }

                then("I can access my newly created group") {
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

                    val encodedId = Base64.getUrlEncoder().withoutPadding().encodeToString(groupId.encodeToByteArray())
                    fetched.headers.firstValue("ETag").orElse(null) shouldBe "\"g1.$encodedId.1\""
                }
            }
        }
    })
