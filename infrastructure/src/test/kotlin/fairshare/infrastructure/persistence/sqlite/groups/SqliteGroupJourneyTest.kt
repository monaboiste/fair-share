package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.AppendResult
import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.EstablishGroupCommand
import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.application.groups.queries.GetGroup
import fairshare.application.groups.queries.GroupView
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.infrastructure.persistence.groups.protobuf.groupEventCodec
import fairshare.infrastructure.persistence.sqlite.UnknownCommitOutcomeException
import fairshare.infrastructure.persistence.sqlite.config.SqliteConfiguration
import fairshare.infrastructure.persistence.sqlite.events.InvalidEventHistoryException
import fairshare.infrastructure.persistence.sqlite.events.SqliteEventStore
import fairshare.infrastructure.persistence.sqlite.events.TestSqliteDatabase
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.dao.DataAccessException
import org.sqlite.SQLiteErrorCode
import org.sqlite.SQLiteException
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

class SqliteGroupJourneyTest :
    ExpectSpec({
        expect("a previously used independent reader and a reopened database see a newly established Group") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val writer = GroupBackend(database.dataSource)
            val reader = GroupBackend(database.newDataSource())
            shouldThrow<GroupNotFoundException> { reader.get(groupId) }

            val establishedId = writer.establishGroup()(command)
            establishedId shouldBe groupId
            reader.get(establishedId) shouldBe initialView

            val reopened = GroupBackend(database.newDataSource())
            reopened.get(establishedId) shouldBe initialView
            reopened.events.load(streamId)?.events?.single()?.payload shouldBe GroupEstablished(name, pln)
            reopened.jdbc.query(
                "SELECT event_type, event_version FROM event WHERE stream_id = :streamId",
                mapOf("streamId" to streamId.value),
            ) { row, _ -> row.getString("event_type") to row.getInt("event_version") } shouldBe
                listOf("group-established" to 1)
        }

        expect("one in-flight read retains its complete snapshot across another instance's commit") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val writer = GroupBackend(database.dataSource)
            val readerSource = PausedRead(database.newDataSource())
            val reader = GroupBackend(readerSource)
            writer.establishGroup()(command) shouldBe groupId
            reader.get(groupId) shouldBe initialView
            val before = readerSource.queries.get()
            val next = initialView.copy(settlementCurrency = eur, revision = StreamRevision(2))

            Executors.newSingleThreadExecutor().use { executor ->
                val read = try {
                    writer.transactions.execute { _ ->
                        writer.events.append(
                            streamId,
                            StreamRevision(1),
                            listOf(pending(SettlementCurrencyChanged(eur))),
                        ) shouldBe AppendResult.Appended(StreamRevision(2))
                        readerSource.arm.set(true)
                        val reading = executor.submit<GroupView> { reader.get(groupId) }
                        readerSource.snapshotStarted.awaitOrFail()
                        writer.jdbc.update(
                            """
                            UPDATE group_view SET settlement_currency = :currency, revision = :revision
                            WHERE group_id = :groupId
                            """.trimIndent(),
                            mapOf(
                                "currency" to eur.code,
                                "revision" to next.revision.value,
                                "groupId" to groupId.value,
                            ),
                        ) shouldBe 1
                        reading
                    }
                } finally {
                    readerSource.resume.countDown()
                }
                checkNotNull(read).get(10, TimeUnit.SECONDS) shouldBe initialView
                readerSource.queries.get() shouldBe before + 1
                reader.get(groupId) shouldBe next
            }
        }

        expect("competing requests establish only one Group and never retry or project the loser") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val first = GroupBackend(database.dataSource)
            val second = GroupBackend(database.newDataSource())
            val inputs = listOf(first to command, second to EstablishGroupCommand(DisplayName("Other trip"), eur))
            val start = CountDownLatch(1)
            Executors.newFixedThreadPool(inputs.size).use { executor ->
                val results = inputs.map { (backend, input) ->
                    executor.submit<Pair<GroupId, EstablishGroupCommand>?> {
                        val appends = mutableListOf<AppendResult>()
                        val projected = mutableListOf<List<GroupEvent>>()
                        val establishGroup = backend.establishGroup(
                            projector = GroupReadModelProjector { id, revision, events ->
                                projected += events
                                backend.views.project(id, revision, events)
                            },
                            append = AppendEvents { id, revision, events ->
                                backend.events.append(id, revision, events).also { appends += it }
                            },
                        )
                        start.awaitOrFail()
                        try {
                            val establishedId = establishGroup(input)
                            appends shouldBe listOf(AppendResult.Appended(StreamRevision(1)))
                            projected shouldBe
                                listOf(listOf(GroupEstablished(input.displayName, input.settlementCurrency)))
                            establishedId to input
                        } catch (_: IllegalStateException) {
                            appends shouldBe listOf(AppendResult.RevisionMismatch)
                            projected shouldBe emptyList()
                            null
                        }
                    }
                }
                start.countDown()
                val (winnerId, winner) = results.mapNotNull { it.get(10, TimeUnit.SECONDS) }.single()
                winnerId shouldBe groupId
                first.get(winnerId) shouldBe GroupView(
                    winnerId,
                    winner.displayName,
                    winner.settlementCurrency,
                    StreamRevision(1),
                )
                first.events.load(streamId)?.events?.single()?.payload shouldBe
                    GroupEstablished(winner.displayName, winner.settlementCurrency)
            }
        }

        expect("a rejected establishment leaves the existing stream and view unchanged") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val writer = GroupBackend(database.dataSource)
            val reader = GroupBackend(database.newDataSource())
            val existingId = writer.establishGroup()(command)
            val history = checkNotNull(reader.events.load(streamId))
            val appends = mutableListOf<AppendResult>()
            val establishGroup = writer.establishGroup(
                projector = GroupReadModelProjector { _, _, _ -> throw AssertionError("must not project") },
                append = AppendEvents { id, revision, events ->
                    writer.events.append(id, revision, events).also { appends += it }
                },
            )

            shouldThrow<IllegalStateException> { establishGroup(EstablishGroupCommand(DisplayName("Other trip"), eur)) }

            appends shouldBe listOf(AppendResult.RevisionMismatch)
            val after = checkNotNull(reader.events.load(streamId))
            after.revision shouldBe history.revision
            after.events shouldBe history.events
            reader.get(existingId) shouldBe initialView
        }

        expect("failure after projection rolls back both writes; a later request can establish the Group") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            val reader = GroupBackend(database.newDataSource())
            val failure = IllegalStateException("projection failed after writing")
            val failing = backend.establishGroup(
                projector = GroupReadModelProjector { id, revision, events ->
                    backend.views.project(id, revision, events)
                    throw failure
                },
            )

            shouldThrow<IllegalStateException> { failing(command) } shouldBeSameInstanceAs failure
            shouldThrow<GroupNotFoundException> { reader.get(groupId) }
            reader.events.load(streamId) shouldBe null
            backend.establishGroup()(command) shouldBe groupId
            reader.get(groupId) shouldBe initialView
        }

        expect("an append is not committed if SQLite suppresses the accompanying Group view write") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            database.executeSql(
                "CREATE TRIGGER suppress_view BEFORE INSERT ON group_view BEGIN SELECT RAISE(IGNORE); END",
            )

            shouldThrow<IllegalStateException> { backend.establishGroup()(command) }
            shouldThrow<GroupNotFoundException> { backend.get(groupId) }
            backend.events.load(streamId) shouldBe null
        }

        expect("a duplicate establishment projection fails rather than overwriting a view") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            val reader = GroupBackend(database.newDataSource())
            database.executeSql(
                """
                CREATE TRIGGER duplicate_view AFTER INSERT ON event_stream
                BEGIN
                    INSERT INTO group_view (group_id, revision, display_name, settlement_currency)
                    VALUES (NEW.stream_id, NEW.revision, 'Unexpected view', 'EUR');
                END
                """.trimIndent(),
            )

            val failure = shouldThrow<DataAccessException> { backend.establishGroup()(command) }
            failure.mostSpecificCause.shouldBeInstanceOf<SQLiteException>().resultCode shouldBe
                SQLiteErrorCode.SQLITE_CONSTRAINT_PRIMARYKEY
            shouldThrow<GroupNotFoundException> { reader.get(groupId) }
            reader.events.load(streamId) shouldBe null
        }

        expect("lost acknowledgement reports uncertainty without retry even when the Group committed") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val lostAck = LostCommitAcknowledgement(database.dataSource)
            val backend = GroupBackend(lostAck)
            val reader = GroupBackend(database.newDataSource())

            val failure = shouldThrow<UnknownCommitOutcomeException> { backend.establishGroup()(command) }
            failure.cause shouldBeSameInstanceAs lostAck.failure
            lostAck.commitAttempts shouldBe 1
            reader.get(groupId) shouldBe initialView
        }

        expect("view access requires the correct transaction boundary") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            val other = GroupBackend(database.newDataSource())
            shouldThrow<IllegalStateException> {
                backend.views.project(groupId, initialView.revision, establishmentEvents)
            }
            other.transactions.executeWithoutResult {
                shouldThrow<IllegalStateException> {
                    backend.views.project(groupId, initialView.revision, establishmentEvents)
                }
                shouldThrow<IllegalStateException> { backend.views.load(groupId) }
                shouldThrow<IllegalStateException> { backend.get(groupId) }
                shouldThrow<IllegalStateException> { backend.establishGroup()(command) }
            }
            backend.transactions.isReadOnly = true
            backend.transactions.executeWithoutResult {
                shouldThrow<IllegalStateException> {
                    backend.views.project(groupId, initialView.revision, establishmentEvents)
                }
            }
            shouldThrow<IllegalStateException> { backend.establishGroup()(command) }
        }

        expect("unsupported event batches are rejected without projecting any events") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            val currencyChange = SettlementCurrencyChanged(eur)
            backend.transactions.executeWithoutResult {
                backend.events.append(streamId, StreamRevision.INITIAL, establishmentEvents.map(::pending))
                listOf(emptyList(), listOf(currencyChange), establishmentEvents + currencyChange).forEach { events ->
                    shouldThrow<IllegalStateException> {
                        backend.views.project(groupId, initialView.revision, events)
                    }
                }
                backend.views.project(groupId, initialView.revision, establishmentEvents)
            }
            backend.get(groupId) shouldBe initialView
        }

        expect("missing counterparts and unequal revisions are consistency failures, not absence") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.transactions.executeWithoutResult {
                backend.events.append(streamId, StreamRevision.INITIAL, listOf(pending(GroupEstablished(name, pln))))
            }
            shouldThrow<IllegalStateException> { backend.get(groupId) }

            backend.transactions.executeWithoutResult {
                backend.views.project(groupId, initialView.revision, establishmentEvents)
            }
            database.executeSql("UPDATE group_view SET revision = 2")
            shouldThrow<IllegalStateException> { backend.get(groupId) }

            database.executeSql("PRAGMA foreign_keys = OFF", "DELETE FROM event", "DELETE FROM event_stream")
            shouldThrow<IllegalStateException> { backend.get(groupId) }
        }

        expect("matching nonpositive revisions are invalid persisted data, not a missing Group") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.establishGroup()(command)

            for (revision in listOf(0, -1)) {
                database.executeSql(
                    "PRAGMA ignore_check_constraints = ON",
                    "UPDATE event_stream SET revision = $revision",
                    "UPDATE group_view SET revision = $revision",
                )

                shouldThrow<IllegalArgumentException> { backend.get(groupId) }
            }
        }

        expect("matching revisions do not conceal invalid persisted view values") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.establishGroup()(command)
            database.executeSql("UPDATE group_view SET settlement_currency = 'unsupported'")

            shouldThrow<InvalidInputException> { backend.get(groupId) }
        }

        expect("matching revisions do not conceal a missing name in a malformed persisted view") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.establishGroup()(command)
            database.executeSql(
                "ALTER TABLE group_view RENAME COLUMN display_name TO old_display_name",
                "ALTER TABLE group_view ADD COLUMN display_name TEXT",
            )

            shouldThrow<IllegalStateException> { backend.get(groupId) }.message shouldBe
                "Missing display_name in persisted Group view"
        }

        expect("matching revisions do not cause GetGroup to decode invalid event payloads") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.establishGroup()(command)
            database.executeSql("UPDATE event SET payload = X'FF'")

            shouldThrow<InvalidEventHistoryException> { backend.events.load(streamId) }
            backend.get(groupId) shouldBe initialView
        }
    })

private val groupId = GroupId("00000000-0000-0000-0000-00000000002b")
private val streamId = StreamId(groupId.value)
private val instant = Instant.parse("2026-06-02T00:15:00Z")
private val name = DisplayName("  Weekend trip  ")
private val pln = Currency.of("PLN")
private val eur = Currency.of("EUR")
private val command = EstablishGroupCommand(name, pln)
private val establishmentEvents = listOf(GroupEstablished(name, pln))
private val initialView = GroupView(groupId, name, pln, StreamRevision(1))

private class GroupBackend(dataSource: DataSource) {
    private val config = SqliteConfiguration()
    val jdbc = config.namedParameterJdbcTemplate(dataSource)
    val transactions = config.transactionTemplate(config.transactionManager(dataSource))
    val events = SqliteEventStore(jdbc, groupEventCodec)
    val views = SqliteGroupViews(jdbc)
    val get = GetGroup(views)

    fun establishGroup(projector: GroupReadModelProjector = views, append: AppendEvents = events) = EstablishGroup(
        append,
        projector,
        transactions,
        Clock.fixed(instant, ZoneOffset.UTC),
        { groupId },
        EventId::random,
    )
}

private fun pending(event: GroupEvent) = PendingEvent(EventId.random(), instant, event)

private fun CountDownLatch.awaitOrFail() {
    check(await(10, TimeUnit.SECONDS)) { "Concurrent operation did not reach the expected point" }
}

private class PausedRead(private val source: DataSource) : DataSource by source {
    val queries = AtomicInteger()
    val arm = AtomicBoolean()
    val snapshotStarted = CountDownLatch(1)
    val resume = CountDownLatch(1)

    override fun getConnection(): Connection {
        val connection = source.connection
        return object : Connection by connection {
            override fun prepareStatement(sql: String): PreparedStatement =
                countQueries(connection.prepareStatement(sql))
        }
    }

    private fun countQueries(statement: PreparedStatement): PreparedStatement =
        object : PreparedStatement by statement {
            override fun executeQuery(): ResultSet {
                queries.incrementAndGet()
                val rows = statement.executeQuery()
                return object : ResultSet by rows {
                    override fun next(): Boolean {
                        val hasNext = rows.next()
                        if (arm.compareAndSet(true, false)) {
                            snapshotStarted.countDown()
                            resume.awaitOrFail()
                        }
                        return hasNext
                    }
                }
            }
        }
}

private class LostCommitAcknowledgement(private val source: DataSource) : DataSource by source {
    val failure = SQLException("commit acknowledgement unavailable")
    var commitAttempts = 0
        private set

    override fun getConnection(): Connection {
        val connection = source.connection
        return object : Connection by connection {
            override fun commit() {
                ++commitAttempts
                connection.commit()
                throw failure
            }
        }
    }
}
