package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.RecordingAppendEvents
import fairshare.application.groups.GroupConfiguration.EstablishGroupConfig
import fairshare.application.transactions.RecordingTransactionManager
import fairshare.application.transactions.RecordingTransactionManager.Operation
import fairshare.application.transactions.RecordingTransactionManager.Operation.BEGIN
import fairshare.application.transactions.RecordingTransactionManager.Operation.COMMIT
import fairshare.application.transactions.RecordingTransactionManager.Operation.ROLLBACK
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive
import org.springframework.transaction.support.TransactionTemplate
import java.lang.reflect.UndeclaredThrowableException
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class EstablishGroupTest :
    BehaviorSpec({
        given("a valid Group command and an append assigning revision seven") {
            val name = DisplayName("Weekend trip")
            val currency = Currency.of("PLN")
            val command = EstablishGroupCommand(name, currency)
            val clock = fixedClock()
            val assignedRevision = StreamRevision(7)
            val appendEvents = RecordingAppendEvents { AppendResult.Appended(assignedRevision) }
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, clock)

            `when`("the Group is established") {
                val groupId = establishGroup(command)

                then("the establishment event is appended and projected using the returned Group ID") {
                    val append = appendEvents.invocations.single()
                    append.streamId shouldBe StreamId(groupId.value)
                    append.expectedRevision shouldBe StreamRevision.INITIAL
                    val event = append.events.single()
                    event.recordedAt shouldBe clock.instant()
                    event.payload shouldBe GroupEstablished(name, currency)

                    val projection = projector.invocations.single()
                    projection.groupId shouldBe groupId
                    projection.revision shouldBe assignedRevision
                    projection.events.single() shouldBeSameInstanceAs event.payload
                    manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }

        given("an append that rejects the expected revision and a transaction that can roll back") {
            val command = groupCommand()
            val appendEvents = RecordingAppendEvents { AppendResult.RevisionMismatch }
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val collision = shouldThrow<GroupIdCollisionException> { establishGroup(command) }

                then("the attempted ID is reported as a collision after rollback, without projection or retry") {
                    appendEvents.invocations.single().streamId shouldBe StreamId(collision.groupId.value)
                    projector.invocations.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("an append that rejects the expected revision and a transaction that cannot roll back") {
            val command = groupCommand()
            val rollback = TransactionSystemException("rollback failed")
            val appendEvents = RecordingAppendEvents { AppendResult.RevisionMismatch }
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager(rollbackFailure = rollback)
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<TransactionSystemException> { establishGroup(command) }

                then("the rollback failure propagates instead of a confirmed ID collision") {
                    thrown shouldBeSameInstanceAs rollback
                    appendEvents.invocations.size shouldBe 1
                    projector.invocations.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("an append port that fails with a technical failure") {
            val command = groupCommand()
            val failure = IllegalStateException("append failed")
            val appendEvents = RecordingAppendEvents { throw failure }
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<IllegalStateException> { establishGroup(command) }

                then("rollback precedes propagation of the original failure, without projection or retry") {
                    thrown shouldBeSameInstanceAs failure
                    appendEvents.invocations.size shouldBe 1
                    projector.invocations.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("an append port that throws a transaction system failure with a nested diagnostic") {
            val command = groupCommand()
            val failure = TransactionSystemException("append failed").apply {
                initApplicationException(IllegalStateException("nested port diagnostic"))
            }
            val appendEvents = RecordingAppendEvents { throw failure }
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<TransactionSystemException> { establishGroup(command) }

                then("the original port failure propagates rather than being mistaken for a rollback failure") {
                    thrown shouldBeSameInstanceAs failure
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("a failing append port and a transaction that cannot roll back") {
            val command = groupCommand()
            val failure = IllegalStateException("append failed")
            val rollbackCause = IllegalStateException("rollback failed")
            val rollback = TransactionSystemException("rollback failed", rollbackCause)
            val appendEvents = RecordingAppendEvents { throw failure }
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager(rollbackFailure = rollback)
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<TransactionSystemException> { establishGroup(command) }

                then("the rollback failure retains the original append failure") {
                    thrown shouldBeSameInstanceAs rollback
                    thrown.cause shouldBeSameInstanceAs rollbackCause
                    thrown.applicationException shouldBeSameInstanceAs failure
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("a projection port that fails with an unchecked exception") {
            val command = groupCommand()
            val failure = IllegalStateException("projection failed")
            val appendEvents = RecordingAppendEvents()
            val projector = GroupReadModelProjector { _, _, _ -> throw failure }
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<IllegalStateException> { establishGroup(command) }

                then("the transaction rolls back and the original projection failure propagates") {
                    thrown shouldBeSameInstanceAs failure
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("a projection port that throws a checked SQL exception and a transaction that can roll back") {
            val command = groupCommand()
            val failure = SQLException("projection failed")
            val appendEvents = RecordingAppendEvents()
            val projector = GroupReadModelProjector { _, _, _ -> throw failure }
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<UndeclaredThrowableException> { establishGroup(command) }

                then("the transaction rolls back and the wrapper retains the original SQL exception") {
                    thrown.cause shouldBeSameInstanceAs failure
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("a projection port that throws a checked SQL exception and a transaction that cannot roll back") {
            val command = groupCommand()
            val failure = SQLException("projection failed")
            val rollback = TransactionSystemException("rollback failed")
            val appendEvents = RecordingAppendEvents()
            val projector = GroupReadModelProjector { _, _, _ -> throw failure }
            val manager = RecordingTransactionManager(rollbackFailure = rollback)
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<TransactionSystemException> { establishGroup(command) }

                then("the rollback failure retains the original SQL exception") {
                    thrown shouldBeSameInstanceAs rollback
                    thrown.applicationException shouldBeSameInstanceAs failure
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("a transaction manager that cannot confirm commit") {
            val command = groupCommand()
            val uncertain = TransactionSystemException("commit acknowledgement lost")
            val appendEvents = RecordingAppendEvents()
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager(commitFailure = uncertain)
            val transactions = TransactionTemplate(manager)
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                val thrown = shouldThrow<TransactionSystemException> { establishGroup(command) }

                then("the commit failure propagates without reporting success or retrying the append or projection") {
                    thrown shouldBeSameInstanceAs uncertain
                    appendEvents.invocations.size shouldBe 1
                    projector.invocations.size shouldBe 1
                    manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }

        given("an ambient transaction") {
            val appendEvents = RecordingAppendEvents()
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            var timestampRequests = 0
            val clock = observingClock(fixedClock()) { timestampRequests++ }
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, clock)

            `when`("Group establishment is requested within that transaction") {
                transactions.executeWithoutResult {
                    shouldThrow<IllegalStateException> {
                        establishGroup(groupCommand())
                    }
                }

                then("the command is rejected before reading the clock or touching either port") {
                    timestampRequests shouldBe 0
                    appendEvents.invocations.shouldBeEmpty()
                    projector.invocations.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }

        given("an observable clock and write ports") {
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val operationsAtTimestamp = mutableListOf<List<Operation>>()
            val clock = observingClock(fixedClock()) { operationsAtTimestamp += manager.operations }
            fun transactionObservation() = isActualTransactionActive() to manager.operations

            val appendTransactions = mutableListOf<Pair<Boolean, List<Operation>>>()
            val appendEvents = RecordingAppendEvents {
                appendTransactions += transactionObservation()
                AppendResult.Appended(StreamRevision(1))
            }
            val projectionTransactions = mutableListOf<Pair<Boolean, List<Operation>>>()
            val appendCountsAtProjection = mutableListOf<Int>()
            val projector = GroupReadModelProjector { _, _, _ ->
                projectionTransactions += transactionObservation()
                appendCountsAtProjection += appendEvents.invocations.size
            }
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, clock)

            `when`("the Group is established") {
                establishGroup(groupCommand())

                then("the clock is read before the transaction and both writes occur inside it, append first") {
                    operationsAtTimestamp.single().shouldBeEmpty()
                    val activeBeforeCommit = true to listOf(BEGIN)
                    appendTransactions.single() shouldBe activeBeforeCommit
                    projectionTransactions.single() shouldBe activeBeforeCommit
                    appendCountsAtProjection shouldBe listOf(1)
                    manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }
    })

private fun groupCommand(): EstablishGroupCommand =
    EstablishGroupCommand(DisplayName("Weekend trip"), Currency.of("PLN"))

private fun fixedClock(): Clock = Clock.fixed(Instant.parse("2026-06-02T00:15:00Z"), ZoneOffset.UTC)

private fun observingClock(clock: Clock, onInstant: () -> Unit): Clock = object : Clock() {
    override fun getZone(): ZoneId = clock.zone

    override fun withZone(zone: ZoneId): Clock = observingClock(clock.withZone(zone), onInstant)

    override fun instant(): Instant {
        onInstant()
        return clock.instant()
    }
}
