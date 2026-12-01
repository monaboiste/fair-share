package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendResult
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.application.groups.commands.EstablishGroupFixture.Step.APPEND
import fairshare.application.groups.commands.EstablishGroupFixture.Step.BEGIN
import fairshare.application.groups.commands.EstablishGroupFixture.Step.COMMIT
import fairshare.application.groups.commands.EstablishGroupFixture.Step.EVENT_ID
import fairshare.application.groups.commands.EstablishGroupFixture.Step.GROUP_ID
import fairshare.application.groups.commands.EstablishGroupFixture.Step.PROJECT
import fairshare.application.groups.commands.EstablishGroupFixture.Step.ROLLBACK
import fairshare.application.groups.commands.EstablishGroupFixture.Step.TIMESTAMP
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupEstablished
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionSystemException
import java.sql.SQLException

class EstablishGroupTest :
    BehaviorSpec({
        given("a new Group and an append that assigns revision seven") {
            `when`("the Group is established") {
                then("it returns the committed Group and projects the exact fact it appends in the transaction") {
                    val fixture = EstablishGroupFixture(append = { AppendResult.Appended(StreamRevision(7)) })
                    val (name, currency) = fixture.command

                    val established = fixture.establishGroup(fixture.command)

                    established shouldBe GroupResult(fixture.groupId, name, currency, GroupRevision(7))
                    established.revision.value shouldBe 7L
                    established.displayName.value shouldBe "Weekend trip"

                    val append = fixture.appendEvents.invocations.single()
                    append.streamId shouldBe StreamId(fixture.groupId.value)
                    append.expectedRevision shouldBe StreamRevision.INITIAL
                    append.events shouldBe listOf(
                        PendingEvent(fixture.eventId, fixture.recordedAt, GroupEstablished(name, currency)),
                    )
                    append.transactionActive shouldBe true

                    val projection = fixture.projector.invocations.single()
                    projection.groupId shouldBe fixture.groupId
                    projection.revision shouldBe GroupRevision(7)
                    projection.events.single() shouldBeSameInstanceAs append.events.single().payload
                    projection.transactionActive shouldBe true

                    fixture.metadataTransactionStates shouldBe listOf(false, false, false)
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, PROJECT, COMMIT)
                }
            }
        }

        given("an append that rejects the expected revision for the generated Group ID") {
            `when`("rollback succeeds") {
                then("the generated ID is reported as a collision without projection or another attempt") {
                    val fixture = EstablishGroupFixture(append = { AppendResult.RevisionMismatch })

                    val collision = shouldThrow<GroupIdCollisionException> { fixture.establishGroup(fixture.command) }

                    collision.groupId shouldBe fixture.groupId
                    fixture.projector.invocations.shouldBeEmpty()
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, ROLLBACK)
                }
            }

            `when`("rollback fails") {
                then("the rollback failure propagates instead of a confirmed ID collision") {
                    val rollback = TransactionSystemException("rollback failed")
                    val fixture = EstablishGroupFixture(
                        append = { AppendResult.RevisionMismatch },
                        rollbackFailure = rollback,
                    )

                    shouldThrow<TransactionSystemException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs rollback
                    fixture.projector.invocations.shouldBeEmpty()
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, ROLLBACK)
                }
            }
        }

        given("a failing append port") {
            `when`("the append throws a technical failure") {
                then("rollback precedes propagation of the original failure, without projection or retry") {
                    val failure = IllegalStateException("append failed")
                    val fixture = EstablishGroupFixture(append = { throw failure })

                    shouldThrow<IllegalStateException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs failure
                    fixture.projector.invocations.shouldBeEmpty()
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, ROLLBACK)
                }
            }

            `when`("the append itself throws a transaction system failure with a nested diagnostic") {
                then("the original port failure propagates rather than being mistaken for a rollback failure") {
                    val failure = TransactionSystemException("append failed").apply {
                        initApplicationException(IllegalStateException("nested port diagnostic"))
                    }
                    val fixture = EstablishGroupFixture(append = { throw failure })

                    shouldThrow<TransactionSystemException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs failure
                    fixture.projector.invocations.shouldBeEmpty()
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, ROLLBACK)
                }
            }

            `when`("rollback also fails") {
                then("the rollback failure is suppressed on the original append failure") {
                    val failure = IllegalStateException("append failed")
                    val rollbackCause = IllegalStateException("rollback failed")
                    val rollback = TransactionSystemException("rollback failed", rollbackCause)
                    val fixture = EstablishGroupFixture(append = { throw failure }, rollbackFailure = rollback)

                    shouldThrow<IllegalStateException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs failure
                    val suppressed = failure.suppressed.single()
                    suppressed shouldBeSameInstanceAs rollback
                    suppressed.cause shouldBeSameInstanceAs rollbackCause
                    fixture.projector.invocations.shouldBeEmpty()
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, ROLLBACK)
                }
            }
        }

        given("a projection port that fails after the append") {
            `when`("projection throws an unchecked failure") {
                then("the transaction rolls back and the original projection failure propagates") {
                    val failure = IllegalStateException("projection failed")
                    val fixture = EstablishGroupFixture(projectionFailure = failure)

                    shouldThrow<IllegalStateException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs failure
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, PROJECT, ROLLBACK)
                }
            }

            `when`("projection throws a checked SQL exception and rollback succeeds") {
                then("the original SQL exception propagates with no suppressed failure") {
                    val failure = SQLException("projection failed")
                    val fixture = EstablishGroupFixture(projectionFailure = failure)

                    shouldThrow<SQLException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs failure
                    failure.suppressed.toList().shouldBeEmpty()
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, PROJECT, ROLLBACK)
                }
            }

            `when`("projection throws a checked SQL exception and rollback fails") {
                then("the original SQL exception propagates with the rollback failure suppressed") {
                    val failure = SQLException("projection failed")
                    val rollback = TransactionSystemException("rollback failed")
                    val fixture = EstablishGroupFixture(projectionFailure = failure, rollbackFailure = rollback)

                    shouldThrow<SQLException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs failure
                    failure.suppressed.single() shouldBeSameInstanceAs rollback
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, PROJECT, ROLLBACK)
                }
            }
        }

        given("a transaction manager that cannot confirm commit") {
            `when`("the append and projection succeed but commit fails") {
                then("the commit failure propagates without reporting success or retrying") {
                    val uncertain = TransactionSystemException("commit acknowledgement lost")
                    val fixture = EstablishGroupFixture(commitFailure = uncertain)

                    shouldThrow<TransactionSystemException> {
                        fixture.establishGroup(fixture.command)
                    } shouldBeSameInstanceAs uncertain
                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, APPEND, PROJECT, COMMIT)
                }
            }
        }

        given("an ambient transaction") {
            `when`("Group establishment is requested in that transaction") {
                then("the command is rejected before generating metadata or touching either port") {
                    val fixture = EstablishGroupFixture()

                    fixture.transactions.executeWithoutResult {
                        shouldThrow<IllegalStateException> { fixture.establishGroup(fixture.command) }
                    }

                    fixture.steps shouldBe listOf(BEGIN, COMMIT)
                }
            }
        }

        given("a transaction template that cannot open a new writable transaction") {
            `when`("its transactions are read-only") {
                then("the command rolls back before appending or projecting") {
                    val fixture = EstablishGroupFixture()
                    fixture.transactions.isReadOnly = true

                    shouldThrow<IllegalStateException> { fixture.establishGroup(fixture.command) }

                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID, BEGIN, ROLLBACK)
                }
            }

            `when`("it only supports an existing transaction and there is none") {
                then("the command is rejected without opening a transaction, appending, or projecting") {
                    val fixture = EstablishGroupFixture()
                    fixture.transactions.propagationBehavior = TransactionDefinition.PROPAGATION_SUPPORTS

                    shouldThrow<IllegalStateException> { fixture.establishGroup(fixture.command) }

                    fixture.steps shouldBe listOf(GROUP_ID, TIMESTAMP, EVENT_ID)
                }
            }
        }
    })
