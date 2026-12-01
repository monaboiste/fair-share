package fairshare.infrastructure.persistence.sqlite.events

import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.Group
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.persistence.groups.protobuf.groupEventCodec
import fairshare.infrastructure.persistence.groups.protobuf.protobufFixture
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import liquibase.Liquibase
import liquibase.database.jvm.JdbcConnection
import liquibase.exception.LiquibaseException
import liquibase.resource.ClassLoaderResourceAccessor
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import javax.sql.DataSource

private const val MASTER = "db/changelog/db.changelog-master.yaml"
private const val V1 = "db/changelog/changes/2026-11-25-create-event-schema.sql"
private const val V2 = "db/changelog/changes/2026-11-26-store-binary-event-payloads.sql"
private const val STREAM_ID = "4614dcfc-eda6-4bcb-936f-0736c622c911"
private const val ESTABLISHMENT_ID = "82859001-9675-4ca6-ac3f-c83218973392"
private const val CHANGE_ID = "558b4f46-87d1-4195-a48c-7cbf53b69109"

class SqliteBinaryEventMigrationTest :
    ExpectSpec({
        expect("fresh provisioning uses a STRICT event table that rejects textual payloads") {
            val source = migrationDataSource("jdbc:sqlite:${tempdir().resolve("fresh.db")}")
            migrate(source, MASTER)
            val jdbc = JdbcTemplate(source)
            jdbc.update("INSERT INTO event_stream VALUES (?, 1, 1)", STREAM_ID)

            shouldThrow<DataAccessException> {
                jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", "text payload")
            }
            val payload = protobufFixture("group-established-v1")
            jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", payload) shouldBe 1
            jdbc.queryForObject("SELECT typeof(payload) FROM event", String::class.java) shouldBe "blob"
        }

        expect("an empty v1 database upgrades to v2 with its foreign key intact") {
            val source = migrationDataSource("jdbc:sqlite:${tempdir().resolve("upgrade.db")}")
            migrate(source, V1)
            val jdbc = JdbcTemplate(source)
            jdbc.schemaVersion() shouldBe 1

            migrate(source, V2)

            jdbc.schemaVersion() shouldBe 2
            val payload = protobufFixture("group-established-v1")
            shouldThrow<DataAccessException> { jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", payload) }
            jdbc.update("INSERT INTO event_stream VALUES (?, 1, 1)", STREAM_ID)
            jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", payload) shouldBe 1
        }

        expect("rerunning the v2 migration preserves both Group facts across database reopen") {
            val url = "jdbc:sqlite:${tempdir().resolve("repeat.db")}"
            val source = migrationDataSource(url)
            migrate(source, V1)
            migrate(source, V2)
            val jdbc = JdbcTemplate(source)
            jdbc.update("INSERT INTO event_stream VALUES (?, 2, 2)", STREAM_ID)
            jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", protobufFixture("group-established-v1"))
            jdbc.insertEvent(
                CHANGE_ID,
                2,
                "settlement-currency-changed",
                protobufFixture("settlement-currency-changed-v1"),
            )

            val reopened = migrationDataSource(url)
            migrate(reopened, V2)

            JdbcTemplate(reopened).schemaVersion() shouldBe 2
            val stream = testEventStore(reopened, groupEventCodec).load(StreamId(STREAM_ID)).shouldNotBeNull()
            stream.revision shouldBe StreamRevision(2)
            val history = stream.events.map { it.payload as GroupEvent }
            val groupId = GroupId(stream.streamId.value)
            (history.first() as GroupEstablished).settlementCurrency.code shouldBe "EUR"
            val current = Group.rehydrate(groupId, stream.revision, history)
            current.id shouldBe GroupId(STREAM_ID)
            current.displayName.value shouldBe "  Café crew ☕  "
            current.settlementCurrency.code shouldBe "CHF"
        }

        expect("v2 migration refuses a v1 database with only a stream header and leaves v1 intact") {
            val source = migrationDataSource("jdbc:sqlite:${tempdir().resolve("header.db")}")
            migrate(source, V1)
            val jdbc = JdbcTemplate(source)
            jdbc.update("INSERT INTO event_stream VALUES (?, 1, 1)", STREAM_ID)

            shouldThrow<LiquibaseException> { migrate(source, V2) }

            jdbc.schemaVersion() shouldBe 1
            jdbc.queryForObject("SELECT stream_id FROM event_stream", String::class.java) shouldBe STREAM_ID
            jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", "legacy payload") shouldBe 1
        }

        expect("v2 migration independently refuses orphaned legacy events and leaves their bytes and schema intact") {
            val url = "jdbc:sqlite:${tempdir().resolve("orphan.db")}"
            val source = migrationDataSource(url)
            migrate(source, V1)
            val orphanConfig = SQLiteConfig().apply { enforceForeignKeys(false) }
            val orphanSource = SQLiteDataSource(orphanConfig).apply { this.url = url }
            val jdbc = JdbcTemplate(orphanSource)
            jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", "legacy payload")

            shouldThrow<LiquibaseException> { migrate(source, V2) }

            jdbc.schemaVersion() shouldBe 1
            jdbc.queryForObject("SELECT payload FROM event", String::class.java) shouldBe "legacy payload"
            jdbc.queryForObject("SELECT typeof(payload) FROM event", String::class.java) shouldBe "text"
        }

        expect("a malformed recorded payload prevents partial replay and identifies the offending event") {
            val source = migrationDataSource("jdbc:sqlite:${tempdir().resolve("corrupt.db")}")
            migrate(source, V1)
            migrate(source, V2)
            val jdbc = JdbcTemplate(source)
            jdbc.update("INSERT INTO event_stream VALUES (?, 2, 2)", STREAM_ID)
            jdbc.insertEvent(ESTABLISHMENT_ID, 1, "group-established", protobufFixture("group-established-v1"))
            jdbc.insertEvent(CHANGE_ID, 2, "settlement-currency-changed", "0a0343".hexToByteArray())

            val failure = shouldThrow<InvalidEventHistoryException> {
                testEventStore(source, groupEventCodec).load(StreamId(STREAM_ID))
            }
            listOf(STREAM_ID, "sequence 2", CHANGE_ID, "settlement-currency-changed", "v1").forEach { identifier ->
                failure.message.shouldNotBeNull() shouldContain identifier
            }
            (failure.cause is IllegalArgumentException) shouldBe true
        }
    })

private fun migrationDataSource(databaseUrl: String): DataSource =
    SQLiteDataSource(SQLiteConfig().apply { enforceForeignKeys(true) }).apply { url = databaseUrl }

private fun migrate(source: DataSource, changelog: String) {
    source.connection.use { connection ->
        ClassLoaderResourceAccessor().use { resources ->
            Liquibase(changelog, resources, JdbcConnection(connection)).use { it.update() }
        }
    }
}

private fun JdbcTemplate.schemaVersion(): Int? = queryForObject("PRAGMA user_version", Int::class.javaObjectType)

private fun JdbcTemplate.insertEvent(eventId: String, sequence: Int, type: String, payload: Any): Int = update(
    """
    INSERT INTO event (event_id, stream_id, sequence, revision, recorded_at, event_type, event_version, payload)
    VALUES (?, ?, ?, ?, '2026-11-27T00:00:00Z', ?, 1, ?)
    """.trimIndent(),
    eventId,
    STREAM_ID,
    sequence,
    sequence,
    type,
    payload,
)
