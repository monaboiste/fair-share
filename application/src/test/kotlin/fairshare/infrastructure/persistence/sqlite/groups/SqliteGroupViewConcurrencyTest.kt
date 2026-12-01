package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.events.commands.AppendResult
import fairshare.application.groups.queries.GroupView
import fairshare.application.groups.queries.LoadGroupView
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.groups.protobuf.groupEventCodec
import fairshare.infrastructure.persistence.sqlite.PausedSnapshotDataSource
import fairshare.infrastructure.persistence.sqlite.TestSqliteDatabase
import fairshare.infrastructure.persistence.sqlite.events.SqliteEventStore
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import java.time.Instant

class SqliteGroupViewConcurrencyTest :
    ExpectSpec({
        expect("an in-flight read keeps its complete snapshot while an independent writer commits a newer revision") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val transactions = database.transactions()
            val events = SqliteEventStore(jdbc, groupEventCodec)
            val groupId = GroupId.random()
            val streamId = StreamId(groupId.value)
            val first = GroupEstablished(DisplayName("Weekend trip"), Currency("PLN"))
            val change = SettlementCurrencyChanged(Currency("EUR"))
            val firstData = groupViewDocument(groupId, first).toString()
            val next = first.copy(settlementCurrency = change.settlementCurrency)
            val nextData = groupViewDocument(groupId, next).toString()
            val recordedAt = Instant.parse("2026-06-02T00:15:00Z")
            transactions.executeWithoutResult {
                events.append(
                    streamId,
                    StreamRevision.INITIAL,
                    listOf(PendingEvent(EventId.random(), recordedAt, first)),
                ) shouldBe AppendResult.Appended(StreamRevision(1))
                jdbc.insertGroupView(groupId, firstData)
            }
            val readerSource = PausedSnapshotDataSource(database.newDataSource())
            val load: LoadGroupView = SqliteGroupViews(database.jdbc(readerSource))

            val inFlight = readerSource.readAcrossCommit(read = { load.load(groupId) }) { pauseReaderAtFirstRow ->
                transactions.executeWithoutResult {
                    events.append(
                        streamId,
                        StreamRevision(1),
                        listOf(PendingEvent(EventId.random(), recordedAt, change)),
                    ) shouldBe AppendResult.Appended(StreamRevision(2))
                    pauseReaderAtFirstRow()
                    jdbc.update(
                        "UPDATE group_view SET data = :data, revision = 2 WHERE group_id = :groupId",
                        mapOf("data" to nextData, "groupId" to groupId.value),
                    ) shouldBe 1
                }
            }

            inFlight shouldBe GroupView(groupId, StreamRevision(1), firstData)
            readerSource.queryCount shouldBe 1
            load.load(groupId) shouldBe GroupView(groupId, StreamRevision(2), nextData)
        }
    })
