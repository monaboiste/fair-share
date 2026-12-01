package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.events.commands.AppendEvents
import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.EstablishGroupCommand
import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.groups.protobuf.groupEventCodec
import fairshare.infrastructure.persistence.sqlite.ConnectionRendezvous
import fairshare.infrastructure.persistence.sqlite.JdbcTransactionProbe
import fairshare.infrastructure.persistence.sqlite.TestSqliteDatabase
import fairshare.infrastructure.persistence.sqlite.UnknownCommitOutcomeException
import fairshare.infrastructure.persistence.sqlite.events.SqliteEventStore
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.core.queryForObject
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import javax.sql.DataSource

class SqliteEstablishGroupTest :
    ExpectSpec({
        val command = EstablishGroupCommand(DisplayName("  Weekend trip  "), Currency("PLN"))

        expect("establishment commits the event and view for an existing reader and after reopening the database") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val reader = SqliteGroupViews(database.jdbc(database.newDataSource()))
            reader.load(GroupId.random()) shouldBe null

            val groupId = database.establishGroup()(command)

            reader.assertEstablishedView(groupId, GroupEstablished(command.displayName, command.settlementCurrency))
            val reopened = database.jdbc(database.newDataSource())
            reopened.assertEstablished(groupId, command)
            reopened.query(
                "SELECT event_type, event_version FROM event WHERE stream_id = :streamId",
                mapOf("streamId" to groupId.value),
            ) { row, _ -> row.getString("event_type") to row.getInt("event_version") } shouldBe
                listOf("group-established" to 1)
        }

        expect("a failure after projection rolls back both writes and a later request can establish a Group") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val projector = SqliteGroupViews(jdbc)
            val failure = IllegalStateException("projection failed after writing")
            val failingProjector = GroupReadModelProjector { id, revision, events ->
                projector.project(id, revision, events)
                jdbc.assertGroupWriteCount(1)
                throw failure
            }
            val establishGroup = EstablishGroup(
                SqliteEventStore(jdbc, groupEventCodec),
                failingProjector,
                database.transactions(),
                clock,
            )

            shouldThrow<IllegalStateException> { establishGroup(command) } shouldBeSameInstanceAs failure

            val reader = database.jdbc(database.newDataSource())
            reader.assertGroupWriteCount(0)
            val groupId = database.establishGroup()(command)
            reader.assertEstablished(groupId, command)
        }

        expect("an insert suppressed by SQLite cannot leave a committed event without its view") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            database.executeSql(
                "CREATE TRIGGER suppress_view BEFORE INSERT ON group_view BEGIN SELECT RAISE(IGNORE); END",
            )
            val establishGroup = database.establishGroup()

            shouldThrow<IllegalStateException> { establishGroup(command) }.message shouldBe
                "Expected to insert exactly one Group view"

            database.jdbc(database.newDataSource()).assertGroupWriteCount(0)
        }

        expect("a lost commit acknowledgement reports uncertainty without retrying either write") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val lostAcknowledgement = SQLException("commit acknowledgement unavailable")
            val probe = JdbcTransactionProbe(database.dataSource, afterCommitFailure = lostAcknowledgement)
            val jdbc = database.jdbc(probe)
            val store = SqliteEventStore(jdbc, groupEventCodec)
            val attemptedStreams = mutableListOf<StreamId>()
            val recordingAppend = AppendEvents { streamId, revision, events ->
                attemptedStreams += streamId
                store.append(streamId, revision, events)
            }
            val establishGroup = EstablishGroup(
                recordingAppend,
                SqliteGroupViews(jdbc),
                database.transactions(probe),
                clock,
            )

            val failure = shouldThrow<UnknownCommitOutcomeException> { establishGroup(command) }

            failure.cause shouldBeSameInstanceAs lostAcknowledgement
            probe.calls.count { it == "commit" } shouldBe 1
            val groupId = GroupId(attemptedStreams.single().value)
            val reader = database.jdbc(database.newDataSource())
            reader.assertGroupWriteCount(1)
            reader.assertEstablished(groupId, command)
        }

        expect("concurrent establishments commit distinct Groups with their own views and histories") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val connect = ConnectionRendezvous(parties = 2)
            val first = database.establishGroup(connect.wrap(database.dataSource))
            val second = database.establishGroup(connect.wrap(database.newDataSource()))
            val other = EstablishGroupCommand(DisplayName("Other trip"), Currency("EUR"))

            Executors.newFixedThreadPool(2).use { executor ->
                val firstResult = executor.submit<GroupId> { first(command) }
                val secondResult = executor.submit<GroupId> { second(other) }
                val firstId = firstResult.get(10, SECONDS)
                val secondId = secondResult.get(10, SECONDS)
                setOf(firstId, secondId).size shouldBe 2

                val reader = database.jdbc(database.newDataSource())
                reader.assertGroupWriteCount(2)
                reader.assertEstablished(firstId, command)
                reader.assertEstablished(secondId, other)
            }
        }
    })

private val clock = Clock.fixed(Instant.parse("2026-06-02T00:15:00Z"), ZoneOffset.UTC)

private fun TestSqliteDatabase.establishGroup(source: DataSource = dataSource): EstablishGroup {
    val jdbc = jdbc(source)
    return EstablishGroup(SqliteEventStore(jdbc, groupEventCodec), SqliteGroupViews(jdbc), transactions(source), clock)
}

private fun NamedParameterJdbcTemplate.assertEstablished(groupId: GroupId, command: EstablishGroupCommand) {
    val expectedEvent = GroupEstablished(command.displayName, command.settlementCurrency)
    SqliteGroupViews(this).assertEstablishedView(groupId, expectedEvent)

    val history = SqliteEventStore(this, groupEventCodec).load(StreamId(groupId.value)).shouldNotBeNull()
    history.revision shouldBe StreamRevision(1)
    history.events.single().payload shouldBe expectedEvent
}

private fun SqliteGroupViews.assertEstablishedView(groupId: GroupId, expectedEvent: GroupEstablished) {
    val view = load(groupId).shouldNotBeNull()
    view.groupId shouldBe groupId
    view.revision shouldBe StreamRevision(1)
    groupViewJson.readTree(view.data) shouldBe groupViewDocument(groupId, expectedEvent)
}

private fun NamedParameterJdbcTemplate.assertGroupWriteCount(expected: Int) {
    jdbcTemplate.queryForObject<Int>("SELECT count(*) FROM event_stream") shouldBe expected
    jdbcTemplate.queryForObject<Int>("SELECT count(*) FROM event") shouldBe expected
    jdbcTemplate.queryForObject<Int>("SELECT count(*) FROM group_view") shouldBe expected
}
