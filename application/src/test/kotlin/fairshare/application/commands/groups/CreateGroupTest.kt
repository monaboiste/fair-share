package fairshare.application.commands.groups

import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.AppendResult
import fairshare.application.commands.ports.GroupReadModelProjector
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.domain.events.DomainEvent
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupCreated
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

class CreateGroupTest :
    ExpectSpec({
        expect("creation projects the appended fact and returns its local candidate at the assigned revision") {
            val tx = RecordingTransactionManager()
            val expected = GroupResult(groupId, name, currency, GroupRevision(7))
            val recordingClock = object : Clock() {
                override fun getZone(): ZoneId = ZoneOffset.UTC

                override fun withZone(zone: ZoneId): Clock = clock.withZone(zone)

                override fun instant(): Instant {
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe false
                    tx.operations += "timestamp"
                    return clock.instant()
                }
            }
            lateinit var appendedFact: DomainEvent
            val create = CreateGroup(
                AppendEvents { stream, revision, events ->
                    stream shouldBe StreamId(groupId.value)
                    revision shouldBe StreamRevision.INITIAL
                    events shouldBe listOf(PendingEvent(eventId, clock.instant(), GroupCreated(name, currency)))
                    appendedFact = events.single().payload
                    tx.operations += "append"
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe true
                    AppendResult.Appended(StreamRevision(7))
                },
                GroupReadModelProjector { id, revision, events ->
                    tx.operations += "project"
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe true
                    id shouldBe groupId
                    revision shouldBe GroupRevision(7)
                    events.single() shouldBeSameInstanceAs appendedFact
                },
                TransactionTemplate(tx),
                recordingClock,
                {
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe false
                    tx.operations += "group ID"
                    groupId
                },
                {
                    TransactionSynchronizationManager.isActualTransactionActive() shouldBe false
                    tx.operations += "event ID"
                    eventId
                },
            )

            val created = create(command)
            created shouldBe expected
            created.revision.value shouldBe 7L
            created.displayName.value shouldBe "Weekend trip"
            tx.operations shouldBe listOf("group ID", "event ID", "timestamp", "begin", "append", "project", "commit")
        }

        expect("a generated ID collision rolls back without projecting or trying another ID") {
            val tx = RecordingTransactionManager()
            var attempts = 0
            var generated = 0
            val create = CreateGroup(
                AppendEvents { _, _, _ ->
                    ++attempts
                    AppendResult.RevisionMismatch
                },
                GroupReadModelProjector { _, _, _ -> throw AssertionError("must not project") },
                TransactionTemplate(tx),
                clock,
                {
                    ++generated
                    groupId
                },
                { eventId },
            )

            shouldThrow<GroupIdCollisionException> { create(command) }.groupId shouldBe groupId
            attempts shouldBe 1
            generated shouldBe 1
            tx.operations shouldBe listOf("begin", "rollback")
        }

        expect("a failed rollback on revision mismatch is not reported as a confirmed ID collision") {
            val rollback = TransactionSystemException("rollback failed")
            val tx = RecordingTransactionManager().apply { rollbackFailure = rollback }
            val create = creator(tx, AppendEvents { _, _, _ -> AppendResult.RevisionMismatch })

            shouldThrow<TransactionSystemException> { create(command) } shouldBeSameInstanceAs rollback
            tx.operations shouldBe listOf("begin", "rollback")
        }

        expect("an append failure rolls back without projecting and propagates the original port failure") {
            val tx = RecordingTransactionManager()
            val failure = IllegalStateException("append failed")
            val create = creator(tx, AppendEvents { _, _, _ -> throw failure })

            shouldThrow<IllegalStateException> { create(command) } shouldBeSameInstanceAs failure
            tx.operations shouldBe listOf("begin", "rollback")
        }

        expect("a projection failure rolls back and propagates the original port failure") {
            val tx = RecordingTransactionManager()
            val failure = IllegalStateException("projection failed")
            val create = creator(tx, appended, GroupReadModelProjector { _, _, _ -> throw failure })

            shouldThrow<IllegalStateException> { create(command) } shouldBeSameInstanceAs failure
            tx.operations shouldBe listOf("begin", "rollback")
        }

        expect("a port's own transaction failure is not confused with a failure during rollback") {
            val tx = RecordingTransactionManager()
            val failure = TransactionSystemException("append failed").apply {
                initApplicationException(IllegalStateException("nested port diagnostic"))
            }
            val create = creator(tx, AppendEvents { _, _, _ -> throw failure })

            shouldThrow<TransactionSystemException> { create(command) } shouldBeSameInstanceAs failure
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
                val failure = SQLException("projection failed")
                val create = creator(tx, appended, GroupReadModelProjector { _, _, _ -> throw failure })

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
                GroupReadModelProjector { _, _, _ -> tx.operations += "project" },
            )

            shouldThrow<TransactionSystemException> { create(command) } shouldBeSameInstanceAs uncertain
            attempts shouldBe 1
            tx.operations shouldBe listOf("begin", "project", "commit")
        }

        expect("creation rejects an ambient transaction before generating metadata or appending") {
            val tx = RecordingTransactionManager()
            val create = CreateGroup(
                AppendEvents { _, _, _ -> throw AssertionError("must not append") },
                GroupReadModelProjector { _, _, _ -> throw AssertionError("must not project") },
                TransactionTemplate(tx),
                clock,
                { throw AssertionError("must not generate a Group ID") },
                { throw AssertionError("must not generate an event ID") },
            )

            TransactionTemplate(tx).executeWithoutResult {
                shouldThrow<IllegalStateException> { create(command) }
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
                val create = CreateGroup(
                    appended,
                    GroupReadModelProjector { _, _, _ -> throw AssertionError("must not project") },
                    template,
                    clock,
                    { groupId },
                    { eventId },
                )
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

private val groupId = GroupId("00000000-0000-0000-0000-000000000001")
private val eventId = EventId(UUID(0, 2))
private val clock = Clock.fixed(Instant.parse("2026-06-02T00:15:00Z"), ZoneOffset.UTC)
private val name = DisplayName("Weekend trip")
private val currency = Currency.of("PLN")
private val command = CreateGroupCommand(name, currency)
private val appended = AppendEvents { _, _, _ -> AppendResult.Appended(StreamRevision(1)) }

private fun creator(
    tx: RecordingTransactionManager,
    append: AppendEvents,
    projector: GroupReadModelProjector =
        GroupReadModelProjector { _, _, _ -> throw AssertionError("must not project") },
) = CreateGroup(append, projector, TransactionTemplate(tx), clock, { groupId }, { eventId })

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
