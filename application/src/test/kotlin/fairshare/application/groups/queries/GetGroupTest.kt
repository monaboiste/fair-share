package fairshare.application.groups.queries

import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.transaction.support.TransactionSynchronizationManager

class GetGroupTest :
    ExpectSpec({
        val groupId = GroupId("00000000-0000-0000-0000-000000000001")

        expect("retrieval returns exactly the committed snapshot from the view port") {
            val snapshot = GroupResult(groupId, DisplayName("Weekend trip"), Currency.of("PLN"), GroupRevision(17))
            var reads = 0
            val get = GetGroup {
                it shouldBe groupId
                ++reads
                snapshot
            }

            get(groupId) shouldBeSameInstanceAs snapshot
            reads shouldBe 1
        }

        expect("a missing view is reported as an absent Group") {
            shouldThrow<GroupNotFoundException> { GetGroup { null }(groupId) }.groupId shouldBe groupId
        }

        expect("query failures propagate unchanged and are not treated as absence") {
            val failure = IllegalStateException("inconsistent Group view")
            shouldThrow<IllegalStateException> { GetGroup { throw failure }(groupId) } shouldBeSameInstanceAs failure
        }

        expect("retrieval rejects an ambient transaction before loading the view") {
            val get = GetGroup { throw AssertionError("must not load") }

            TransactionSynchronizationManager.setActualTransactionActive(true)
            try {
                shouldThrow<IllegalStateException> { get(groupId) }
            } finally {
                TransactionSynchronizationManager.setActualTransactionActive(false)
            }
        }
    })
