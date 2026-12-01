package fairshare.infrastructure.persistence.sqlite.events

import fairshare.application.events.commands.AppendResult
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import fairshare.infrastructure.persistence.groups.protobuf.groupEventCodec
import fairshare.infrastructure.persistence.sqlite.TestSqliteDatabase
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.jdbc.core.JdbcTemplate

class SqliteEventStoreInvalidHistoryTest :
    ExpectSpec({
        val streamId = StreamId("damaged-stream")

        expect("an invalid recorded Group value identifies the failing row and retains only safe validation details") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource, groupEventCodec)
            val established = pending(GroupEstablished(DisplayName("crew"), Currency("EUR")))
            val changed = pending(SettlementCurrencyChanged(Currency("CHF")))
            store.append(streamId, StreamRevision.INITIAL, listOf(established, changed)) shouldBe
                AppendResult.Appended(StreamRevision(1))
            val secret = "private rejected currency"
            val payload = byteArrayOf(0x0a, secret.length.toByte()) + secret.encodeToByteArray()
            withContext(Dispatchers.IO) {
                JdbcTemplate(database.dataSource).update("UPDATE event SET payload = ? WHERE sequence = 2", payload)
            }

            val failure = shouldThrow<InvalidEventHistoryException> { store.load(streamId) }

            failure.message shouldBe "Invalid history for stream ${streamId.value}, sequence 2, " +
                "event ${changed.eventId.value} (settlement-currency-changed v1)"
            val validation = failure.cause.shouldBeInstanceOf<IllegalArgumentException>()
            validation.cause.shouldBeInstanceOf<InvalidInputException>().code shouldBe
                ValidationErrorCode.UNSUPPORTED_CURRENCY
            failure.stackTraceToString() shouldNotContain secret
        }

        val corruptions = mapOf(
            "unsupported event type" to listOf("UPDATE event SET event_type = 'test.unknown' WHERE sequence = 2"),
            "unsupported event version" to listOf("UPDATE event SET event_version = 2 WHERE sequence = 2"),
            "event version overflowing an integer" to listOf(
                "PRAGMA ignore_check_constraints = ON",
                "UPDATE event SET event_version = 4294967297 WHERE sequence = 2",
            ),
            "malformed JSON payload" to listOf("UPDATE event SET payload = X'7B' WHERE sequence = 2"),
            "JSON payload without a required field" to listOf("UPDATE event SET payload = X'7B7D' WHERE sequence = 2"),
            "invalid event UUID" to listOf("UPDATE event SET event_id = 'not-a-uuid' WHERE sequence = 2"),
            "noncanonical event UUID" to listOf("UPDATE event SET event_id = '1-1-1-1-1' WHERE sequence = 2"),
            "invalid recorded instant" to listOf("UPDATE event SET recorded_at = 'not-an-instant' WHERE sequence = 2"),
            "header revision ahead of the last event" to listOf("UPDATE event_stream SET revision = 3"),
            "header sequence ahead of the last event" to listOf("UPDATE event_stream SET last_sequence = 5"),
            "header with no events" to listOf("DELETE FROM event"),
            "events with no header" to listOf("PRAGMA foreign_keys = OFF", "DELETE FROM event_stream"),
            "gap in the event sequence" to listOf("DELETE FROM event WHERE sequence = 2"),
            "gap between batch revisions" to listOf(
                "UPDATE event SET revision = 3 WHERE sequence >= 3",
                "UPDATE event_stream SET revision = 3",
            ),
            "regression in batch revisions" to listOf(
                "UPDATE event SET revision = 1 WHERE sequence = 4",
                "UPDATE event_stream SET revision = 1",
            ),
        )
        corruptions.forEach { (description, commands) ->
            expect("loading rejects $description instead of returning a partial or missing history") {
                val database = TestSqliteDatabase(tempdir().resolve("events.db"))
                val store = testEventStore(database.dataSource)
                store.append(
                    streamId,
                    StreamRevision.INITIAL,
                    listOf(pending(TestCreated("original")), pending(TestRenamed("second"))),
                ) shouldBe AppendResult.Appended(StreamRevision(1))
                store.append(
                    streamId,
                    StreamRevision(1),
                    listOf(pending(TestRenamed("third")), pending(TestRenamed("fourth"))),
                ) shouldBe AppendResult.Appended(StreamRevision(2))
                database.executeSql(*commands.toTypedArray())

                shouldThrow<InvalidEventHistoryException> { store.load(streamId) }
            }
        }
    })
