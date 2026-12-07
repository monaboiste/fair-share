package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.LoadEvents
import fairshare.application.events.commands.RecordingAppendEvents
import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupVersionMismatchException
import fairshare.application.transactions.RecordingTransactionManager
import fairshare.application.transactions.RecordingTransactionManager.Operation.BEGIN
import fairshare.application.transactions.RecordingTransactionManager.Operation.COMMIT
import fairshare.application.transactions.RecordingTransactionManager.Operation.ROLLBACK
import fairshare.domain.events.DomainEvent
import fairshare.domain.events.EventEnvelope
import fairshare.domain.events.EventId
import fairshare.domain.events.EventStream
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.GroupReplayException
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.datatest.withData
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionOperations
import org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive
import org.springframework.transaction.support.TransactionTemplate
import java.lang.reflect.UndeclaredThrowableException
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class ChangeSettlementCurrencyTest :
    ExpectSpec({
        expect("a currency change appends and projects its fact before returning the assigned revision") {
            val assigned = StreamRevision(7)
            val fixture = CurrencyChangeFixture(appendResult = {
                isActualTransactionActive() shouldBe true
                AppendResult.Appended(assigned)
            })
            val change = fixture.useCase(
                project = GroupReadModelProjector { id, revision, facts ->
                    isActualTransactionActive() shouldBe true
                    fixture.append.invocations.size shouldBe 1
                    fixture.projector.project(id, revision, facts)
                },
            )

            change(command()) shouldBe ChangeSettlementCurrencyOutcome(groupId, displayName, euros, assigned)
            val append = fixture.append.invocations.single()
            append.streamId shouldBe streamId
            append.expectedRevision shouldBe firstRevision
            val fact = append.events.single()
            fact.recordedAt shouldBe now
            fact.payload shouldBe SettlementCurrencyChanged(euros)
            val projection = fixture.projector.invocations.single()
            projection.groupId shouldBe groupId
            projection.revision shouldBe assigned
            projection.events.single() shouldBeSameInstanceAs fact.payload
            fixture.clockReads shouldBe 1
            fixture.loads shouldBe listOf(streamId)
            fixture.manager.operations shouldBe listOf(BEGIN, COMMIT)
        }

        expect("retaining the current currency returns the snapshot without a transaction or event metadata") {
            val fixture = CurrencyChangeFixture(snapshot(established, SettlementCurrencyChanged(euros)))

            fixture.useCase()(command(StreamRevision(2))) shouldBe
                ChangeSettlementCurrencyOutcome(groupId, displayName, euros, StreamRevision(2))
            fixture.loads shouldBe listOf(streamId)
            fixture.assertNoWrite()
        }

        expect("a stale revision fails even when the requested currency is already current") {
            val fixture = CurrencyChangeFixture(snapshot(established, SettlementCurrencyChanged(euros)))

            shouldThrow<GroupVersionMismatchException> { fixture.useCase()(command()) }.groupId shouldBe groupId
            fixture.loads shouldBe listOf(streamId)
            fixture.assertNoWrite()
        }

        expect("losing the conditional append reports the same mismatch after rollback, with no projection or retry") {
            val fixture = CurrencyChangeFixture(appendResult = { AppendResult.RevisionMismatch })

            shouldThrow<GroupVersionMismatchException> { fixture.useCase()(command()) }.groupId shouldBe groupId
            fixture.loads shouldBe listOf(streamId)
            fixture.append.invocations.size shouldBe 1
            fixture.projector.invocations.shouldBeEmpty()
            fixture.manager.operations shouldBe listOf(BEGIN, ROLLBACK)
        }

        expect("a missing stream is distinct from a stale one") {
            val fixture = CurrencyChangeFixture(history = null)
            shouldThrow<GroupNotFoundException> { fixture.useCase()(command()) }.groupId shouldBe groupId
            fixture.loads shouldBe listOf(streamId)
            fixture.assertNoWrite()
        }

        expect("a stale request cannot conceal an invalid recorded transition") {
            val invalid = snapshot(established, SettlementCurrencyChanged(zloty))
            val fixture = CurrencyChangeFixture(invalid)

            val failure = shouldThrow<IllegalStateException> { fixture.useCase()(command()) }
            failure.cause.shouldBeInstanceOf<GroupReplayException>().sequence shouldBe 2L
            failure.message.shouldNotBeNull() shouldContain invalid.events.last().eventId.value.toString()
            fixture.assertNoWrite()
        }

        withData(
            nameFn = { it.first },
            "history for another stream" to snapshot(established, id = StreamId(GroupId.random().value)),
            "history containing a non-Group fact" to snapshot(established, object : DomainEvent {}),
        ) { (_, history) ->
            val fixture = CurrencyChangeFixture(history)
            shouldThrow<IllegalStateException> { fixture.useCase()(command()) }
            fixture.assertNoWrite()
        }

        expect("the initial stream revision is not a Group precondition") {
            shouldThrow<IllegalArgumentException> { command(StreamRevision.INITIAL) }
        }

        expect("a command inside a caller's transaction is rejected before loading or writing") {
            val fixture = CurrencyChangeFixture()
            TransactionTemplate(fixture.manager).executeWithoutResult {
                shouldThrow<IllegalStateException> { fixture.useCase()(command()) }
                fixture.loads.shouldBeEmpty()
                fixture.clockReads shouldBe 0
                fixture.append.invocations.shouldBeEmpty()
                fixture.projector.invocations.shouldBeEmpty()
            }
            fixture.manager.operations shouldBe listOf(BEGIN, COMMIT)
        }

        expect("a checked projection failure rolls back the append and retains its cause") {
            val fixture = CurrencyChangeFixture()
            val fault = SQLException("projection failed")
            val change = fixture.useCase(project = GroupReadModelProjector { _, _, _ -> throw fault })

            shouldThrow<UndeclaredThrowableException> { change(command()) }.cause shouldBeSameInstanceAs fault
            fixture.manager.operations shouldBe listOf(BEGIN, ROLLBACK)
            fixture.loads shouldBe listOf(streamId)
            fixture.append.invocations.size shouldBe 1
        }

        expect("an append failure remains available if rollback also fails") {
            val fault = IllegalStateException("append failed")
            val rollback = TransactionSystemException("rollback failed")
            val fixture = CurrencyChangeFixture(
                manager = RecordingTransactionManager(rollbackFailure = rollback),
                appendResult = { throw fault },
            )

            val failure = shouldThrow<TransactionSystemException> { fixture.useCase()(command()) }
            failure shouldBeSameInstanceAs rollback
            failure.applicationException shouldBeSameInstanceAs fault
            fixture.manager.operations shouldBe listOf(BEGIN, ROLLBACK)
            fixture.projector.invocations.shouldBeEmpty()
            fixture.append.invocations.size shouldBe 1
        }

        expect("a failed rollback does not turn an append mismatch into a confirmed non-commit response") {
            val rollback = TransactionSystemException("rollback failed")
            val fixture = CurrencyChangeFixture(
                manager = RecordingTransactionManager(rollbackFailure = rollback),
                appendResult = { AppendResult.RevisionMismatch },
            )

            shouldThrow<TransactionSystemException> { fixture.useCase()(command()) } shouldBeSameInstanceAs rollback
            fixture.projector.invocations.shouldBeEmpty()
            fixture.manager.operations shouldBe listOf(BEGIN, ROLLBACK)
        }

        expect("an unconfirmed commit propagates without reporting success or retrying") {
            val uncertain = TransactionSystemException("commit acknowledgement lost")
            val fixture = CurrencyChangeFixture(manager = RecordingTransactionManager(commitFailure = uncertain))

            shouldThrow<TransactionSystemException> { fixture.useCase()(command()) } shouldBeSameInstanceAs uncertain
            fixture.loads shouldBe listOf(streamId)
            fixture.append.invocations.size shouldBe 1
            fixture.projector.invocations.size shouldBe 1
            fixture.manager.operations shouldBe listOf(BEGIN, COMMIT)
        }

        expect("a later committed change cannot replace the first command's response") {
            val earlier = CurrencyChangeFixture()
            val francs = Currency("CHF")
            val later = CurrencyChangeFixture(
                snapshot(established, SettlementCurrencyChanged(euros)),
                appendResult = { AppendResult.Appended(StreamRevision(3)) },
            )
            val tx = object : TransactionTemplate(earlier.manager) {
                override fun <T> execute(action: TransactionCallback<T>): T = super.execute(action).also {
                    earlier.manager.operations shouldBe listOf(BEGIN, COMMIT)
                    later.useCase()(command(StreamRevision(2), francs)).settlementCurrency shouldBe francs
                    later.manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }

            val response = earlier.useCase(transactions = tx)(command())

            response shouldBe ChangeSettlementCurrencyOutcome(groupId, displayName, euros, StreamRevision(2))
            earlier.loads shouldBe listOf(streamId)
            earlier.append.invocations.size shouldBe 1
        }
    })

private val groupId = GroupId.random()
private val streamId = StreamId(groupId.value)
private val firstRevision = StreamRevision(1)
private val now = Instant.parse("2026-06-02T00:15:00Z")
private val displayName = DisplayName("Weekend trip")
private val zloty = Currency("PLN")
private val euros = Currency("EUR")
private val established = GroupEstablished(displayName, zloty)

private fun command(revision: StreamRevision = firstRevision, currency: Currency = euros) =
    ChangeSettlementCurrencyCommand(groupId, revision, currency)

private fun snapshot(vararg facts: DomainEvent, id: StreamId = streamId): EventStream = EventStream(
    id,
    StreamRevision(facts.size.toLong()),
    facts.mapIndexed { index, fact ->
        val sequence = index + 1L
        EventEnvelope(EventId.random(), id, sequence, StreamRevision(sequence), Instant.EPOCH, fact)
    },
)

private class CurrencyChangeFixture(
    history: EventStream? = snapshot(established),
    val manager: RecordingTransactionManager = RecordingTransactionManager(),
    appendResult: () -> AppendResult = { AppendResult.Appended(StreamRevision(2)) },
) {
    val loads = mutableListOf<StreamId>()
    var clockReads = 0
        private set
    val append = RecordingAppendEvents(appendResult)
    val projector = RecordingGroupReadModelProjector()
    private val load = LoadEvents { id ->
        isActualTransactionActive() shouldBe false
        loads += id
        history
    }
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)

        override fun instant(): Instant {
            manager.operations.shouldBeEmpty()
            clockReads++
            return now
        }
    }

    fun useCase(
        project: GroupReadModelProjector = projector,
        transactions: TransactionOperations = TransactionTemplate(manager),
    ) = ChangeSettlementCurrency(load, append, project, transactions, clock)

    fun assertNoWrite() {
        manager.operations.shouldBeEmpty()
        append.invocations.shouldBeEmpty()
        projector.invocations.shouldBeEmpty()
        clockReads shouldBe 0
    }
}
