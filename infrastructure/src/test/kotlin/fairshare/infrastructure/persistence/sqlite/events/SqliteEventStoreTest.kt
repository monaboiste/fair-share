package fairshare.infrastructure.persistence.sqlite.events

import fairshare.application.commands.ports.AppendResult
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.ConnectionHolder
import org.springframework.jdbc.datasource.DataSourceUtils
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Instant

class SqliteEventStoreTest :
    ExpectSpec({
        val streamId = StreamId("first-stream")

        expect("creating the adapter rejects a JDBC template with no data source") {
            val jdbc = NamedParameterJdbcTemplate(JdbcTemplate())

            shouldThrow<IllegalArgumentException> { SqliteEventStore(jdbc, TestEventCodec()) }.message shouldBe
                "SQLite event store requires a data source"
        }

        expect("a nonexistent stream has no history") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource)

            store.load(streamId) shouldBe null
        }

        expect("each batch advances the revision once and reloads exact envelopes in sequence order") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource)
            val created = pending(TestCreated("original"), Instant.parse("2026-03-05T10:15:30.876543219Z"))
            val renamed = pending(TestRenamed("second"), Instant.parse("2026-03-05T10:15:30.123456781Z"))
            val renamedAgain = pending(TestRenamed("third"), Instant.parse("2026-03-05T10:15:29.111222333Z"))
            val initialEvents = listOf(created.envelope(streamId, 1, 1), renamed.envelope(streamId, 2, 1))

            store.append(streamId, StreamRevision.INITIAL, listOf(created, renamed)) shouldBe
                AppendResult.Appended(StreamRevision(1))
            val initial = store.load(streamId).shouldNotBeNull()
            initial.streamId shouldBe streamId
            initial.revision shouldBe StreamRevision(1)
            initial.events shouldBe initialEvents

            store.append(streamId, StreamRevision(1), listOf(renamedAgain)) shouldBe
                AppendResult.Appended(StreamRevision(2))
            val updated = store.load(streamId).shouldNotBeNull()
            updated.streamId shouldBe streamId
            updated.revision shouldBe StreamRevision(2)
            updated.events shouldBe initialEvents + renamedAgain.envelope(streamId, 3, 2)
        }

        expect("stale, future, and create-only revisions cannot change an existing stream") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource)
            val created = pending(TestCreated("original"))
            val renamed = pending(TestRenamed("second"))
            store.append(streamId, StreamRevision.INITIAL, listOf(created))
            store.append(streamId, StreamRevision(1), listOf(renamed))

            listOf(StreamRevision.INITIAL, StreamRevision(1), StreamRevision(3)).forEach { expected ->
                store.append(streamId, expected, listOf(pending(TestRenamed("conflict")))) shouldBe
                    AppendResult.RevisionMismatch
            }

            store.load(streamId).shouldNotBeNull().apply {
                revision shouldBe StreamRevision(2)
                events shouldBe listOf(created.envelope(streamId, 1, 1), renamed.envelope(streamId, 2, 2))
            }
        }

        expect("a positive expected revision cannot create a missing stream") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource)

            store.append(streamId, StreamRevision(1), listOf(pending(TestCreated("missing")))) shouldBe
                AppendResult.RevisionMismatch
            store.load(streamId) shouldBe null
        }

        expect("different streams advance their revisions and sequences independently") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource)
            val otherId = StreamId("other-stream")
            val first = pending(TestCreated("first"))
            val other = pending(TestCreated("other"))
            val renamed = pending(TestRenamed("first renamed"))

            store.append(streamId, StreamRevision.INITIAL, listOf(first))
            store.append(otherId, StreamRevision.INITIAL, listOf(other)) shouldBe
                AppendResult.Appended(StreamRevision(1))
            store.append(streamId, StreamRevision(1), listOf(renamed)) shouldBe
                AppendResult.Appended(StreamRevision(2))

            store.load(streamId).shouldNotBeNull().events shouldBe
                listOf(first.envelope(streamId, 1, 1), renamed.envelope(streamId, 2, 2))
            store.load(otherId).shouldNotBeNull().apply {
                revision shouldBe StreamRevision(1)
                events shouldBe listOf(other.envelope(otherId, 1, 1))
            }
        }

        expect("append rejects a call without a transaction before opening a connection") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val resources = TestJdbcResources(database.dataSource)
            val store = SqliteEventStore(NamedParameterJdbcTemplate(resources), TestEventCodec())
            val batch = listOf(pending(TestCreated("original")))

            shouldThrow<IllegalStateException> { store.append(streamId, StreamRevision.INITIAL, batch) }

            resources.openedCount shouldBe 0
            resources.statementCount shouldBe 0
            testEventStore(database.newDataSource()).load(streamId) shouldBe null
        }

        expect("transaction synchronization without a physical transaction cannot authorize an append") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val resources = TestJdbcResources(database.dataSource)
            val store = SqliteEventStore(NamedParameterJdbcTemplate(resources), TestEventCodec())
            val batch = listOf(pending(TestCreated("original")))
            val transactions = testTransactions(resources).apply {
                propagationBehavior = TransactionDefinition.PROPAGATION_SUPPORTS
            }

            transactions.executeWithoutResult {
                shouldThrow<IllegalStateException> { store.append(streamId, StreamRevision.INITIAL, batch) }
                resources.openedCount shouldBe 0
                resources.statementCount shouldBe 0
            }

            testEventStore(database.newDataSource()).load(streamId) shouldBe null
        }

        expect("a bound connection with auto-commit disabled cannot authorize an append without a Spring transaction") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val resources = TestJdbcResources(database.dataSource)
            val store = SqliteEventStore(NamedParameterJdbcTemplate(resources), TestEventCodec())
            val batch = listOf(pending(TestCreated("original")))

            resources.connection.use { connection ->
                connection.autoCommit = false
                TransactionSynchronizationManager.bindResource(resources, ConnectionHolder(connection))
                try {
                    val failure = shouldThrow<IllegalStateException> {
                        store.append(streamId, StreamRevision.INITIAL, batch)
                    }
                    failure.message shouldBe "SQLite writes require an active transaction"
                    resources.statementCount shouldBe 0
                } finally {
                    TransactionSynchronizationManager.unbindResource(resources)
                    connection.rollback()
                }
            }

            testEventStore(database.newDataSource()).load(streamId) shouldBe null
        }

        expect("a transaction on another data source cannot authorize an append even with a synchronized connection") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val resources = TestJdbcResources(database.dataSource)
            val store = SqliteEventStore(NamedParameterJdbcTemplate(resources), TestEventCodec())
            val batch = listOf(pending(TestCreated("original")))
            val transactions = testTransactions(database.newDataSource())

            transactions.executeWithoutResult {
                shouldThrow<IllegalStateException> { store.append(streamId, StreamRevision.INITIAL, batch) }
                resources.openedCount shouldBe 0

                val connection = DataSourceUtils.getConnection(resources)
                try {
                    shouldThrow<IllegalStateException> { store.append(streamId, StreamRevision.INITIAL, batch) }
                    resources.openedCount shouldBe 1
                    resources.statementCount shouldBe 0
                } finally {
                    DataSourceUtils.releaseConnection(connection, resources)
                }
            }

            testEventStore(database.newDataSource()).load(streamId) shouldBe null
        }

        expect("a read-only transaction on the matching data source cannot authorize an append") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val resources = TestJdbcResources(database.dataSource)
            val store = SqliteEventStore(NamedParameterJdbcTemplate(resources), TestEventCodec())
            val batch = listOf(pending(TestCreated("original")))
            val transactions = testTransactions(resources).apply { isReadOnly = true }

            transactions.executeWithoutResult {
                shouldThrow<IllegalStateException> { store.append(streamId, StreamRevision.INITIAL, batch) }
                resources.openedCount shouldBe 1
                resources.statementCount shouldBe 0
            }

            testEventStore(database.newDataSource()).load(streamId) shouldBe null
        }

        expect("an appended revision is visible inside the caller's transaction but does not survive its rollback") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = SqliteEventStore(NamedParameterJdbcTemplate(database.dataSource), TestEventCodec())
            val outside = testEventStore(database.newDataSource())
            val created = pending(TestCreated("original"))

            testTransactions(database.dataSource).executeWithoutResult { status ->
                store.append(streamId, StreamRevision.INITIAL, listOf(created)) shouldBe
                    AppendResult.Appended(StreamRevision(1))
                store.load(streamId).shouldNotBeNull().events shouldBe listOf(created.envelope(streamId, 1, 1))
                outside.load(streamId) shouldBe null
                status.setRollbackOnly()
            }

            outside.load(streamId) shouldBe null
        }

        expect("a mismatch neither changes history nor marks the caller's transaction for rollback") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = SqliteEventStore(NamedParameterJdbcTemplate(database.dataSource), TestEventCodec())
            val created = pending(TestCreated("original"))
            testEventStore(database.dataSource).append(streamId, StreamRevision.INITIAL, listOf(created))

            testTransactions(database.dataSource).executeWithoutResult { status ->
                store.append(streamId, StreamRevision(2), listOf(pending(TestRenamed("conflict")))) shouldBe
                    AppendResult.RevisionMismatch
                status.isRollbackOnly shouldBe false
                store.load(streamId).shouldNotBeNull().apply {
                    revision shouldBe StreamRevision(1)
                    events shouldBe listOf(created.envelope(streamId, 1, 1))
                }
                status.setRollbackOnly()
            }
        }

        expect("a new store instance can read and append to persisted history") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource)
            val created = pending(TestCreated("original"))
            val renamed = pending(TestRenamed("after reopening"))
            store.append(streamId, StreamRevision.INITIAL, listOf(created))

            val reopened = testEventStore(database.newDataSource())
            reopened.load(streamId).shouldNotBeNull().apply {
                revision shouldBe StreamRevision(1)
                events shouldBe listOf(created.envelope(streamId, 1, 1))
            }
            reopened.append(streamId, StreamRevision(1), listOf(renamed)) shouldBe
                AppendResult.Appended(StreamRevision(2))
            testEventStore(database.newDataSource()).load(streamId).shouldNotBeNull().events shouldBe
                listOf(created.envelope(streamId, 1, 1), renamed.envelope(streamId, 2, 2))
        }

        expect("initializing the schema again preserves events and the stream revision") {
            val database = TestSqliteDatabase(tempdir().resolve("events.db"))
            val store = testEventStore(database.dataSource)
            val created = pending(TestCreated("original"))
            store.append(streamId, StreamRevision.INITIAL, listOf(created))

            database.initializeSchema()
            database.initializeSchema()

            store.load(streamId).shouldNotBeNull().apply {
                revision shouldBe StreamRevision(1)
                events shouldBe listOf(created.envelope(streamId, 1, 1))
            }
        }
    })
