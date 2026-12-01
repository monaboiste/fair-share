package fairshare.application.groups.queries

import fairshare.application.groups.GroupConfiguration.GetGroupConfig
import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.application.transactions.RecordingTransactionManager
import fairshare.application.transactions.RecordingTransactionManager.Operation.BEGIN
import fairshare.application.transactions.RecordingTransactionManager.Operation.COMMIT
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.transaction.support.TransactionTemplate

class GetGroupTest :
    BehaviorSpec({
        given("a committed Group view") {
            val groupId = groupId()
            val snapshot = GroupResult(groupId, DisplayName("Weekend trip"), Currency.of("PLN"), GroupRevision(17))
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

        given("an ambient transaction template and a Group view port") {
            val groupId = groupId()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val reads = mutableListOf<GroupId>()
            val getGroup = GetGroupConfig().getGroup { id ->
                reads += id
                null
            }

            `when`("the Group is requested within an ambient transaction") {
                transactions.executeWithoutResult {
                    shouldThrow<IllegalStateException> { getGroup(groupId) }
                }

                then("the query is rejected before loading the view") {
                    reads.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }
    })

private fun groupId(): GroupId = GroupId("00000000-0000-0000-0000-000000000001")
