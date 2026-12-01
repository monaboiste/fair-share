package fairshare.application.groups.commands

import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.RecordingAppendEvents
import fairshare.application.groups.commands.EstablishGroupFixture.Step.APPEND
import fairshare.application.groups.commands.EstablishGroupFixture.Step.BEGIN
import fairshare.application.groups.commands.EstablishGroupFixture.Step.COMMIT
import fairshare.application.groups.commands.EstablishGroupFixture.Step.EVENT_ID
import fairshare.application.groups.commands.EstablishGroupFixture.Step.GROUP_ID
import fairshare.application.groups.commands.EstablishGroupFixture.Step.PROJECT
import fairshare.application.groups.commands.EstablishGroupFixture.Step.ROLLBACK
import fairshare.application.groups.commands.EstablishGroupFixture.Step.TIMESTAMP
import fairshare.application.transactions.RecordingTransactionManager
import fairshare.domain.events.EventId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

internal class EstablishGroupFixture(
    append: () -> AppendResult = { AppendResult.Appended(StreamRevision(1)) },
    projectionFailure: Exception? = null,
    commitFailure: RuntimeException? = null,
    rollbackFailure: RuntimeException? = null,
) {
    enum class Step {
        GROUP_ID,
        TIMESTAMP,
        EVENT_ID,
        BEGIN,
        APPEND,
        PROJECT,
        COMMIT,
        ROLLBACK,
    }

    val groupId = GroupId("00000000-0000-0000-0000-000000000001")
    val eventId = EventId(UUID(0, 2))
    val recordedAt: Instant = Instant.parse("2026-06-02T00:15:00Z")
    val command = EstablishGroupCommand(DisplayName("Weekend trip"), Currency.of("PLN"))

    private val recordedSteps = mutableListOf<Step>()
    private val recordedMetadataTransactionStates = mutableListOf<Boolean>()
    val steps: List<Step> get() = recordedSteps.toList()
    val metadataTransactionStates: List<Boolean> get() = recordedMetadataTransactionStates.toList()

    private val manager = RecordingTransactionManager(
        commitFailure = commitFailure,
        rollbackFailure = rollbackFailure,
    ) { operation ->
        recordedSteps += when (operation) {
            RecordingTransactionManager.Operation.BEGIN -> BEGIN
            RecordingTransactionManager.Operation.COMMIT -> COMMIT
            RecordingTransactionManager.Operation.ROLLBACK -> ROLLBACK
        }
    }
    val transactions = TransactionTemplate(manager)
    val appendEvents = RecordingAppendEvents(append) { recordedSteps += APPEND }
    val projector = RecordingGroupReadModelProjector(projectionFailure) { recordedSteps += PROJECT }

    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = Clock.fixed(recordedAt, zone)

        override fun instant(): Instant {
            recordMetadata(TIMESTAMP)
            return recordedAt
        }
    }

    val establishGroup = EstablishGroup(
        appendEvents,
        projector,
        transactions,
        clock,
        {
            recordMetadata(GROUP_ID)
            groupId
        },
        {
            recordMetadata(EVENT_ID)
            eventId
        },
    )

    private fun recordMetadata(step: Step) {
        recordedSteps += step
        recordedMetadataTransactionStates += TransactionSynchronizationManager.isActualTransactionActive()
    }
}
