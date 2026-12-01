package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.RecordingAppendEvents
import fairshare.application.groups.GroupConfiguration.EstablishGroupConfig
import fairshare.application.groups.GroupRevision
import fairshare.application.transactions.RecordingTransactionManager
import fairshare.application.transactions.RecordingTransactionManager.Operation
import fairshare.application.transactions.RecordingTransactionManager.Operation.BEGIN
import fairshare.application.transactions.RecordingTransactionManager.Operation.COMMIT
import fairshare.application.transactions.RecordingTransactionManager.Operation.ROLLBACK
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive
import org.springframework.transaction.support.TransactionTemplate
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class EstablishGroupTest :
    BehaviorSpec({
        given("a new Group with known metadata and an append that assigns revision seven") {
            val command = groupCommand()
            val groupId = GroupId("00000000-0000-0000-0000-000000000001")
            val eventId = EventId(UUID(0, 2))
            val recordedAt = Instant.parse("2026-06-02T00:15:00Z")
            val clock = Clock.fixed(recordedAt, ZoneOffset.UTC)
            val appendEvents = RecordingAppendEvents { AppendResult.Appended(StreamRevision(7)) }
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val establishGroup = EstablishGroup(appendEvents, projector, transactions, clock, { groupId }, { eventId })

            `when`("the Group is established") {
                val established = establishGroup(command)

                then("it returns the committed Group and projects the exact fact it appends at the assigned revision") {
                    val (name, currency) = command
                    established.groupId shouldBe groupId
                    established.displayName shouldBe name
                    established.settlementCurrency shouldBe currency
                    established.revision.value shouldBe 7L

                    val append = appendEvents.invocations.single()
                    append.streamId shouldBe StreamId(groupId.value)
                    append.expectedRevision shouldBe StreamRevision.INITIAL
                    append.events shouldBe listOf(PendingEvent(eventId, recordedAt, GroupEstablished(name, currency)))

                    val projection = projector.invocations.single()
                    projection.groupId shouldBe groupId
                    projection.revision shouldBe GroupRevision(7)
                    projection.events.single() shouldBeSameInstanceAs append.events.single().payload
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
                val thrown = shouldThrow<IllegalStateException> { establishGroup(command) }

                then("the rollback failure is suppressed on the original append failure") {
                    thrown shouldBeSameInstanceAs failure
                    val suppressed = thrown.suppressed.single()
                    suppressed shouldBeSameInstanceAs rollback
                    suppressed.cause shouldBeSameInstanceAs rollbackCause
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
                val thrown = shouldThrow<SQLException> { establishGroup(command) }

                then("the transaction rolls back and the original SQL exception has no suppressed failure") {
                    thrown shouldBeSameInstanceAs failure
                    thrown.suppressed.toList().shouldBeEmpty()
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
                val thrown = shouldThrow<SQLException> { establishGroup(command) }

                then("the original SQL exception propagates with the rollback failure suppressed") {
                    thrown shouldBeSameInstanceAs failure
                    thrown.suppressed.single() shouldBeSameInstanceAs rollback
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

        given("a transaction template and observable metadata suppliers") {
            val command = groupCommand()
            val appendEvents = RecordingAppendEvents()
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            var groupIdRequests = 0
            var eventIdRequests = 0
            var timestampRequests = 0
            val clock = observingClock(fixedClock()) { timestampRequests++ }
            val establishGroup = EstablishGroup(
                appendEvents = appendEvents,
                projector = projector,
                transactions = transactions,
                clock = clock,
                newGroupId = {
                    groupIdRequests++
                    GroupId.random()
                },
                newEventId = {
                    eventIdRequests++
                    EventId.random()
                },
            )

            `when`("Group establishment is requested within an ambient transaction") {
                transactions.executeWithoutResult {
                    shouldThrow<IllegalStateException> { establishGroup(command) }
                }

                then("the command is rejected before generating metadata or touching either port") {
                    groupIdRequests shouldBe 0
                    eventIdRequests shouldBe 0
                    timestampRequests shouldBe 0
                    appendEvents.invocations.shouldBeEmpty()
                    projector.invocations.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }

        given("a read-only transaction template") {
            val command = groupCommand()
            val appendEvents = RecordingAppendEvents()
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager).apply { isReadOnly = true }
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted") {
                shouldThrow<IllegalStateException> { establishGroup(command) }

                then("the command rolls back before appending or projecting") {
                    appendEvents.invocations.shouldBeEmpty()
                    projector.invocations.shouldBeEmpty()
                    manager.operations shouldBe listOf(BEGIN, ROLLBACK)
                }
            }
        }

        given("a transaction template that supports joining an existing transaction but cannot start one") {
            val command = groupCommand()
            val appendEvents = RecordingAppendEvents()
            val projector = RecordingGroupReadModelProjector()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager).apply {
                propagationBehavior = TransactionDefinition.PROPAGATION_SUPPORTS
            }
            val establishGroup =
                EstablishGroupConfig().establishGroup(appendEvents, projector, transactions, fixedClock())

            `when`("Group establishment is attempted with no ambient transaction") {
                shouldThrow<IllegalStateException> { establishGroup(command) }

                then("the command is rejected without opening a transaction, appending, or projecting") {
                    appendEvents.invocations.shouldBeEmpty()
                    projector.invocations.shouldBeEmpty()
                    manager.operations.shouldBeEmpty()
                }
            }
        }

        given("observable metadata suppliers and write ports") {
            val command = groupCommand()
            val manager = RecordingTransactionManager()
            val transactions = TransactionTemplate(manager)
            val operationsAtGroupId = mutableListOf<List<Operation>>()
            val operationsAtEventId = mutableListOf<List<Operation>>()
            val operationsAtTimestamp = mutableListOf<List<Operation>>()
            val clock = observingClock(fixedClock()) { operationsAtTimestamp += manager.operations }
            fun transactionObservation() = isActualTransactionActive() to manager.operations

            val appendTransactions = mutableListOf<Pair<Boolean, List<Operation>>>()
            val appendEvents = AppendEvents { _, _, _ ->
                appendTransactions += transactionObservation()
                AppendResult.Appended(StreamRevision(1))
            }
            val projectionTransactions = mutableListOf<Pair<Boolean, List<Operation>>>()
            val appendCountsAtProjection = mutableListOf<Int>()
            val projector = GroupReadModelProjector { _, _, _ ->
                projectionTransactions += transactionObservation()
                appendCountsAtProjection += appendTransactions.size
            }
            val establishGroup = EstablishGroup(
                appendEvents = appendEvents,
                projector = projector,
                transactions = transactions,
                clock = clock,
                newGroupId = {
                    operationsAtGroupId += manager.operations
                    GroupId.random()
                },
                newEventId = {
                    operationsAtEventId += manager.operations
                    EventId.random()
                },
            )

            `when`("the Group is established") {
                establishGroup(command)

                then("metadata precedes the transaction and both writes occur inside it, append first") {
                    operationsAtGroupId.single().shouldBeEmpty()
                    operationsAtEventId.single().shouldBeEmpty()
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
