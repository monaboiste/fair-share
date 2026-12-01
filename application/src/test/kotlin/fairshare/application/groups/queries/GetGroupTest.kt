package fairshare.application.groups.queries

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
        val groupId = GroupId("00000000-0000-0000-0000-000000000001")

        given("a committed Group view") {
            `when`("the Group is requested") {
                then("the addressed view is loaded once and returned unchanged") {
                    val snapshot =
                        GroupResult(groupId, DisplayName("Weekend trip"), Currency.of("PLN"), GroupRevision(17))
                    val reads = mutableListOf<GroupId>()
                    val get = GetGroup { id ->
                        reads += id
                        snapshot
                    }

                    val result = get(groupId)

                    result shouldBeSameInstanceAs snapshot
                    reads shouldBe listOf(groupId)
                }
            }
        }

        given("no committed view for the Group") {
            `when`("the Group is requested") {
                then("the requested Group is reported as missing") {
                    val get = GetGroup { null }

                    shouldThrow<GroupNotFoundException> { get(groupId) }.groupId shouldBe groupId
                }
            }
        }

        given("a view port that fails to load the Group") {
            `when`("the Group is requested") {
                then("the original technical failure propagates rather than being treated as absence") {
                    val failure = IllegalStateException("inconsistent Group view")
                    val get = GetGroup { throw failure }

                    shouldThrow<IllegalStateException> { get(groupId) } shouldBeSameInstanceAs failure
                }
            }
        }

        given("an ambient transaction") {
            `when`("the Group is requested within that transaction") {
                then("the query is rejected before loading the view") {
                    val manager = RecordingTransactionManager()
                    val reads = mutableListOf<GroupId>()
                    val get = GetGroup { id ->
                        reads += id
                        null
                    }

                    TransactionTemplate(manager).executeWithoutResult {
                        shouldThrow<IllegalStateException> { get(groupId) }
                    }

                    reads.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }
    })
