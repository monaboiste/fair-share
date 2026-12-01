package fairshare.application.groups.queries

import fairshare.application.groups.GroupConfiguration.GetGroupConfig
import fairshare.application.groups.GroupNotFoundException
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs

class GetGroupTest :
    BehaviorSpec({
        given("a committed Group view") {
            val groupId = groupId()
            val name = DisplayName("Weekend trip")
            val revision = StreamRevision(17)
            val snapshot = GroupView(groupId, name, Currency.of("PLN"), revision)
            val reads = mutableListOf<GroupId>()
            val loadGroupView = LoadGroupView { id ->
                reads += id
                snapshot
            }
            val getGroup = GetGroupConfig().getGroup(loadGroupView)

            `when`("the Group is requested") {
                val result = getGroup(groupId)

                then("the addressed view is loaded once and returned unchanged") {
                    result shouldBeSameInstanceAs snapshot
                    result.displayName shouldBe name
                    result.revision shouldBe revision
                    reads shouldBe listOf(groupId)
                }
            }
        }

        given("no committed view for the Group") {
            val groupId = groupId()
            val getGroup = GetGroupConfig().getGroup { null }

            `when`("the Group is requested") {
                val failure = shouldThrow<GroupNotFoundException> { getGroup(groupId) }

                then("the requested Group is reported as missing") {
                    failure.groupId shouldBe groupId
                }
            }
        }

        given("a view port that fails to load the Group") {
            val groupId = groupId()
            val failure = IllegalStateException("inconsistent Group view")
            val getGroup = GetGroupConfig().getGroup { throw failure }

            `when`("the Group is requested") {
                val thrown = shouldThrow<IllegalStateException> { getGroup(groupId) }

                then("the original technical failure propagates rather than being treated as absence") {
                    thrown shouldBeSameInstanceAs failure
                }
            }
        }
    })

private fun groupId(): GroupId = GroupId("00000000-0000-0000-0000-000000000001")
