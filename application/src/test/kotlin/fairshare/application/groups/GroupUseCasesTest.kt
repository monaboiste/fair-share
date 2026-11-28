package fairshare.application.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.commands.groups.CreateGroupCommand
import fairshare.application.commands.groups.GroupIdCollisionException
import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.AppendResult
import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupCreated
import fairshare.domain.groups.GroupDisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class GroupUseCasesTest :
    ExpectSpec({
        expect("creation appends the initial fact once and returns its candidate at the assigned revision") {
            val tx = RecordingTransactionManager()
            val expected = GroupResult(view, GroupRevision(7))
            var idCalls = 0
            var eventIdCalls = 0
            var clockReads = 0
            val countingClock = object : Clock() {
                override fun getZone(): ZoneId = ZoneOffset.UTC

                override fun withZone(zone: ZoneId): Clock = clock.withZone(zone)

                override fun instant(): Instant {
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe false
                    ++clockReads
                    return clock.instant()
                }
            }
            var saved: GroupResult? = null
            val create = CreateGroup(
                AppendEvents { stream, revision, events ->
                    stream shouldBe StreamId(groupId.value.toString())
                    revision shouldBe StreamRevision.INITIAL
                    events shouldBe listOf(PendingEvent(eventId, clock.instant(), GroupCreated(name, currency)))
                    tx.operations += "append"
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe true
                    AppendResult.Appended(StreamRevision(7))
                },
                SaveGroupView {
                    tx.operations += "save"
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe true
                    saved = it
                },
                TransactionTemplate(tx),
                countingClock,
                {
                    ++idCalls
                    groupId
                },
                {
                    ++eventIdCalls
                    eventId
                },
            )

            val created = create(command)
            created shouldBe expected
            created.revision.value shouldBe 7L
            created.view.displayName.value shouldBe "Weekend trip"
            saved shouldBe expected
            idCalls shouldBe 1
            eventIdCalls shouldBe 1
            clockReads shouldBe 1
            tx.operations shouldBe listOf("begin", "append", "save", "commit")
        }

        expect("a generated ID collision rolls back without saving or trying another ID") {
            val tx = RecordingTransactionManager()
            var attempts = 0
            val create = creator(
                tx,
                AppendEvents { _, _, _ ->
                    ++attempts
                    AppendResult.RevisionMismatch
                },
            )

            shouldThrow<GroupIdCollisionException> { create(command) }.groupId shouldBe groupId
            attempts shouldBe 1
            tx.operations shouldBe listOf("begin", "rollback")
        }

        expect("a save failure rolls back and propagates the original port failure") {
            val tx = RecordingTransactionManager()
            val failure = IllegalStateException("view write failed")
            val create = creator(tx, appended, SaveGroupView { throw failure })

            shouldThrow<IllegalStateException> { create(command) } shouldBeSameInstanceAs failure
            tx.operations shouldBe listOf("begin", "rollback")
        }

        expect("rollback failure does not erase the original technical port failure") {
            val tx = RecordingTransactionManager()
            val failure = IllegalStateException("append failed")
            val rollback = IllegalStateException("rollback failed")
            tx.rollbackFailure = TransactionSystemException("rollback failed", rollback)
            val create = creator(tx, AppendEvents { _, _, _ -> throw failure })

            shouldThrow<IllegalStateException> { create(command) } shouldBeSameInstanceAs failure
            failure.suppressed.single().cause shouldBeSameInstanceAs rollback
        }

        expect("a checked write failure propagates unchanged whether or not rollback succeeds") {
            listOf(null, TransactionSystemException("rollback failed")).forEach { rollback ->
                val tx = RecordingTransactionManager().apply { rollbackFailure = rollback }
                val failure = SQLException("view failed")
                val create = creator(tx, appended, SaveGroupView { throw failure })

                shouldThrow<SQLException> { create(command) } shouldBeSameInstanceAs failure
                failure.suppressed.singleOrNull() shouldBe rollback
                tx.operations shouldBe listOf("begin", "rollback")
            }
        }

        expect("an unconfirmed commit produces no success or retry") {
            val tx = RecordingTransactionManager()
            val uncertain = TransactionSystemException("commit acknowledgement lost")
            tx.commitFailure = uncertain
            var attempts = 0
            val create = creator(
                tx,
                AppendEvents { _, _, _ ->
                    ++attempts
                    AppendResult.Appended(StreamRevision(1))
                },
                SaveGroupView {},
            )

            shouldThrow<TransactionSystemException> { create(command) } shouldBeSameInstanceAs uncertain
            attempts shouldBe 1
            tx.operations shouldBe listOf("begin", "commit")
        }

        expect("a query returns only the complete view at its revision or signals absence") {
            val result = GroupResult(view, GroupRevision(17))
            var reads = 0
            val get = GetGroup {
                it shouldBe groupId
                ++reads
                result
            }
            get(groupId) shouldBeSameInstanceAs result
            reads shouldBe 1
            shouldThrow<GroupNotFoundException> { GetGroup { null }(groupId) }.groupId shouldBe groupId
        }

        expect("query failures propagate unchanged and are not treated as absence") {
            val failure = IllegalStateException("inconsistent Group view")
            shouldThrow<IllegalStateException> { GetGroup { throw failure }(groupId) } shouldBeSameInstanceAs failure
        }

        expect("command and query entry points reject ambient transactions before invoking ports") {
            val tx = RecordingTransactionManager()
            val create = creator(tx, AppendEvents { _, _, _ -> error("must not append") })
            val get = GetGroup { GroupResult(view, GroupRevision(1)) }

            TransactionTemplate(tx).executeWithoutResult {
                shouldThrow<IllegalStateException> { create(command) }
                shouldThrow<IllegalStateException> { get(groupId) }
            }
            tx.operations shouldBe listOf("begin", "commit")
        }

        expect("an append cannot run in a transaction template configured not to open a writable transaction") {
            val tx = RecordingTransactionManager()
            val readOnly = TransactionTemplate(tx).apply { isReadOnly = true }
            val supports = TransactionTemplate(tx).apply {
                propagationBehavior = TransactionDefinition.PROPAGATION_SUPPORTS
            }
            listOf(readOnly, supports).forEach { template ->
                val create = CreateGroup(appended, SaveGroupView {}, template, clock, { groupId }, { eventId })
                shouldThrow<IllegalStateException> { create(command) }
            }
            tx.operations shouldBe listOf("begin", "rollback")
        }

        expect("Group revisions are positive and can use the full positive Long range") {
            shouldThrow<IllegalArgumentException> { GroupRevision(0) }
            shouldThrow<IllegalArgumentException> { GroupRevision(-1) }
            GroupRevision(1).value shouldBe 1L
            GroupRevision(Long.MAX_VALUE).value shouldBe Long.MAX_VALUE
        }
    })

private val groupId = GroupId(UUID(0, 1))
private val eventId = EventId(UUID(0, 2))
private val clock = Clock.fixed(Instant.parse("2026-06-02T00:15:00Z"), ZoneOffset.UTC)
private val name = GroupDisplayName.of("Weekend trip")
private val currency = Currency.of("PLN")
private val command = CreateGroupCommand(name, currency)
private val view = GroupView(groupId, name, currency)
private val appended = AppendEvents { _, _, _ -> AppendResult.Appended(StreamRevision(1)) }

private fun creator(
    tx: RecordingTransactionManager,
    append: AppendEvents,
    save: SaveGroupView = SaveGroupView { error("must not save") },
) = CreateGroup(append, save, TransactionTemplate(tx), clock, { groupId }, { eventId })

private class RecordingTransactionManager : AbstractPlatformTransactionManager() {
    val operations = mutableListOf<String>()
    var commitFailure: RuntimeException? = null
    var rollbackFailure: RuntimeException? = null

    override fun doGetTransaction(): Any = Any()

    override fun doBegin(transaction: Any, definition: TransactionDefinition) {
        operations += "begin"
    }

    override fun doCommit(status: DefaultTransactionStatus) {
        operations += "commit"
        commitFailure?.let { throw it }
    }

    override fun doRollback(status: DefaultTransactionStatus) {
        operations += "rollback"
        rollbackFailure?.let { throw it }
    }
}
