package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.commands.groups.CreateGroupCommand
import fairshare.application.commands.ports.AppendEvents
import fairshare.application.commands.ports.AppendResult
import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupCreated
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.infrastructure.persistence.sqlite.UnknownCommitOutcomeException
import fairshare.infrastructure.persistence.sqlite.config.SqliteConfiguration
import fairshare.infrastructure.persistence.sqlite.events.GroupEventCodec
import fairshare.infrastructure.persistence.sqlite.events.InvalidEventHistoryException
import fairshare.infrastructure.persistence.sqlite.events.SqliteEventStore
import fairshare.infrastructure.persistence.sqlite.events.TestSqliteDatabase
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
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
        expect("a previously used independent reader and a reopened database see a successful creation") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val writer = GroupBackend(database.dataSource)
            val reader = GroupBackend(database.newDataSource())
            shouldThrow<GroupNotFoundException> { reader.get(groupId) }

            val created = writer.create()(command)
            created shouldBe initialResult
            reader.get(groupId) shouldBe created

            val reopened = GroupBackend(database.newDataSource())
            reopened.get(groupId) shouldBe created
            reopened.events.load(streamId)?.events?.single()?.payload shouldBe GroupCreated(name, pln)
        }

        expect("one in-flight read retains its complete snapshot across another instance's commit") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val writer = GroupBackend(database.dataSource)
            val readerSource = PausedRead(database.newDataSource())
            val reader = GroupBackend(readerSource)
            val old = writer.create()(command)
            reader.get(groupId) shouldBe old
            val before = readerSource.queries.get()
            val next = old.copy(settlementCurrency = eur, revision = GroupRevision(2))

            Executors.newSingleThreadExecutor().use { executor ->
                val read = try {
                    writer.transactions.execute { _ ->
                        writer.events.append(
                            streamId,
                            StreamRevision(1),
                            listOf(pending(SettlementCurrencyChanged(eur))),
                        ) shouldBe AppendResult.Appended(StreamRevision(2))
                        readerSource.arm.set(true)
                        val reading = executor.submit<GroupResult> { reader.get(groupId) }
                        readerSource.snapshotStarted.awaitOrFail()
                        writer.views.save(next)
                        reading
                    }
                } finally {
                    readerSource.resume.countDown()
                }
                checkNotNull(read).get(10, TimeUnit.SECONDS) shouldBe old
                readerSource.queries.get() shouldBe before + 1
                reader.get(groupId) shouldBe next
            }
        }

        expect("competing creations commit only one Group and never retry or save the loser") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val first = GroupBackend(database.dataSource)
            val second = GroupBackend(database.newDataSource())
            val inputs = listOf(first to command, second to CreateGroupCommand(DisplayName("Other trip"), eur))
            val start = CountDownLatch(1)
            Executors.newFixedThreadPool(inputs.size).use { executor ->
                val results = inputs.map { (backend, input) ->
                    executor.submit<GroupResult?> {
                        val appends = mutableListOf<AppendResult>()
                        val saves = mutableListOf<GroupResult>()
                        val create = backend.create(
                            save = SaveGroupView {
                                saves += it
                                backend.views.save(it)
                            },
                            append = AppendEvents { id, revision, events ->
                                backend.events.append(id, revision, events).also { appends += it }
                            },
                        )
                        start.awaitOrFail()
                        try {
                            create(input).also {
                                appends shouldBe listOf(AppendResult.Appended(StreamRevision(1)))
                                saves shouldBe listOf(it)
                            }
                        } catch (_: IllegalStateException) {
                            appends shouldBe listOf(AppendResult.RevisionMismatch)
                            saves shouldBe emptyList()
                            null
                        }
                    }
                }
                start.countDown()
                val winner = results.mapNotNull { it.get(10, TimeUnit.SECONDS) }.single()
                first.get(groupId) shouldBe winner
                first.events.load(streamId)?.events?.single()?.payload shouldBe
                    GroupCreated(winner.displayName, winner.settlementCurrency)
            }
        }

        expect("failure after view save rolls back both writes; a subsequent explicit request can create the Group") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            val reader = GroupBackend(database.newDataSource())
            val failure = IllegalStateException("save failed after writing")
            val failing = backend.create(
                save = SaveGroupView {
                    backend.views.save(it)
                    throw failure
                },
            )

            shouldThrow<IllegalStateException> { failing(command) } shouldBeSameInstanceAs failure
            shouldThrow<GroupNotFoundException> { reader.get(groupId) }
            reader.events.load(streamId) shouldBe null
            backend.create()(command) shouldBe initialResult
        }

        expect("an append is not committed if SQLite suppresses the accompanying Group view write") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            database.executeSql(
                "CREATE TRIGGER suppress_view BEFORE INSERT ON group_view BEGIN SELECT RAISE(IGNORE); END",
            )

            shouldThrow<IllegalStateException> { backend.create()(command) }
            shouldThrow<GroupNotFoundException> { backend.get(groupId) }
            backend.events.load(streamId) shouldBe null
        }

        expect("lost acknowledgement reports uncertainty without retry even when the Group committed") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val lostAck = LostCommitAcknowledgement(database.dataSource)
            val backend = GroupBackend(lostAck)
            val reader = GroupBackend(database.newDataSource())

            val failure = shouldThrow<UnknownCommitOutcomeException> { backend.create()(command) }
            failure.cause shouldBeSameInstanceAs lostAck.failure
            lostAck.commitAttempts shouldBe 1
            reader.get(groupId) shouldBe initialResult
        }

        expect("view access requires the correct transaction boundary") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            val other = GroupBackend(database.newDataSource())
            shouldThrow<IllegalStateException> { backend.views.save(initialResult) }
            other.transactions.executeWithoutResult {
                shouldThrow<IllegalStateException> { backend.views.save(initialResult) }
                shouldThrow<IllegalStateException> { backend.views.load(groupId) }
                shouldThrow<IllegalStateException> { backend.get(groupId) }
                shouldThrow<IllegalStateException> { backend.create()(command) }
            }
            backend.transactions.isReadOnly = true
            backend.transactions.executeWithoutResult {
                shouldThrow<IllegalStateException> { backend.views.save(initialResult) }
            }
            shouldThrow<IllegalStateException> { backend.create()(command) }
        }

        expect("missing counterparts and unequal revisions are consistency failures, not absence") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.transactions.executeWithoutResult {
                backend.events.append(streamId, StreamRevision.INITIAL, listOf(pending(GroupCreated(name, pln))))
            }
            shouldThrow<IllegalStateException> { backend.get(groupId) }

            backend.transactions.executeWithoutResult {
                backend.views.save(initialResult.copy(revision = GroupRevision(2)))
            }
            shouldThrow<IllegalStateException> { backend.get(groupId) }

            database.executeSql("PRAGMA foreign_keys = OFF", "DELETE FROM event", "DELETE FROM event_stream")
            shouldThrow<IllegalStateException> { backend.get(groupId) }
        }

        expect("matching revisions do not conceal invalid persisted view values") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.create()(command)
            database.executeSql("UPDATE group_view SET settlement_currency = 'unsupported'")

            shouldThrow<InvalidInputException> { backend.get(groupId) }
        }

        expect("matching revisions do not cause GetGroup to decode invalid event payloads") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val backend = GroupBackend(database.dataSource)
            backend.create()(command)
            database.executeSql("UPDATE event SET payload = X'FF'")

            shouldThrow<InvalidEventHistoryException> { backend.events.load(streamId) }
            backend.get(groupId) shouldBe initialResult
        }
    })

private val groupId = GroupId("00000000-0000-0000-0000-00000000002b")
private val streamId = StreamId(groupId.value)
private val instant = Instant.parse("2026-06-02T00:15:00Z")
private val name = DisplayName("  Weekend trip  ")
private val pln = Currency.of("PLN")
private val eur = Currency.of("EUR")
private val command = CreateGroupCommand(name, pln)
private val initialResult = GroupResult(groupId, name, pln, GroupRevision(1))

private class GroupBackend(dataSource: DataSource) {
    private val config = SqliteConfiguration()
    private val jdbc = config.namedParameterJdbcTemplate(dataSource)
    val transactions = config.transactionTemplate(config.transactionManager(dataSource))
    val events = SqliteEventStore(jdbc, GroupEventCodec)
    val views = SqliteGroupViews(jdbc)
    val get = GetGroup(views)

    fun create(save: SaveGroupView = views, append: AppendEvents = events) = CreateGroup(
        append,
        save,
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
