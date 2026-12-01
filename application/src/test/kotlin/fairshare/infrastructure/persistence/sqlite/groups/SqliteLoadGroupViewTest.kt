package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.groups.queries.GroupView
import fairshare.application.groups.queries.LoadGroupView
import fairshare.domain.events.EventId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.persistence.sqlite.TestSqliteDatabase
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe

class SqliteLoadGroupViewTest :
    ExpectSpec({
        val groupId = GroupId.random()

        expect("a Group with neither a stream nor a view is absent") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val load: LoadGroupView = SqliteGroupViews(database.jdbc())

            load.load(groupId) shouldBe null
        }

        expect("the stored JSON is returned verbatim without interpreting its fields") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val load: LoadGroupView = SqliteGroupViews(jdbc)
            val data = """
                {
                  "settlementCurrency" : "unsupported",
                  "arbitraryField" : [ null, 2 ]
                }
            """.trimIndent() + "\n"
            jdbc.insertGroupStream(groupId, revision = 4)
            jdbc.insertGroupView(groupId, data, revision = 4)

            load.load(groupId) shouldBe GroupView(groupId, StreamRevision(4), data)
        }

        expect("a stream without a view is inconsistent, not absent") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val load: LoadGroupView = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId)

            shouldThrow<IllegalStateException> { load.load(groupId) }.message shouldBe
                "Inconsistent Group ${groupId.value}: stream revision 1, view revision null"
        }

        expect("a view without its stream is inconsistent, not absent") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val load: LoadGroupView = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId)
            jdbc.insertGroupView(groupId, "{}")
            database.executeSql("PRAGMA foreign_keys = OFF", "DELETE FROM event_stream")

            shouldThrow<IllegalStateException> { load.load(groupId) }.message shouldBe
                "Inconsistent Group ${groupId.value}: stream revision null, view revision 1"
        }

        expect("unequal stream and view revisions are inconsistent, not absent") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val load: LoadGroupView = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId)
            jdbc.insertGroupView(groupId, "{}", revision = 2)

            shouldThrow<IllegalStateException> { load.load(groupId) }.message shouldBe
                "Inconsistent Group ${groupId.value}: stream revision 1, view revision 2"
        }

        listOf(0, -1).forEach { revision ->
            expect("matching revisions of $revision are invalid, not absent") {
                val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
                val jdbc = database.jdbc()
                val load: LoadGroupView = SqliteGroupViews(jdbc)
                jdbc.insertGroupStream(groupId)
                jdbc.insertGroupView(groupId, "{}")
                database.executeSql(
                    "PRAGMA ignore_check_constraints = ON",
                    "UPDATE event_stream SET revision = $revision",
                    "UPDATE group_view SET revision = $revision",
                )

                shouldThrow<IllegalArgumentException> { load.load(groupId) }
            }
        }

        expect("matching revisions cannot conceal missing JSON data") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val load: LoadGroupView = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId)
            jdbc.insertGroupView(groupId, "{}")
            database.executeSql(
                "ALTER TABLE group_view RENAME COLUMN data TO old_data",
                "ALTER TABLE group_view ADD COLUMN data TEXT",
            )

            shouldThrow<IllegalStateException> { load.load(groupId) }.message shouldBe
                "Missing data in persisted Group view"
        }

        expect("loading a view does not decode malformed event payloads") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val load: LoadGroupView = SqliteGroupViews(jdbc)
            val data = """{"displayName":"Weekend trip"}"""
            jdbc.insertGroupStream(groupId)
            jdbc.insertGroupView(groupId, data)
            jdbc.update(
                """
                INSERT INTO event (
                    event_id, stream_id, sequence, revision, recorded_at, event_type, event_version, payload
                ) VALUES (
                    :id, :streamId, 1, 1, '2026-06-02T00:15:00Z', 'group-established', 1, X'FF'
                )
                """.trimIndent(),
                mapOf("id" to EventId.random().value, "streamId" to groupId.value),
            ) shouldBe 1

            load.load(groupId) shouldBe GroupView(groupId, StreamRevision(1), data)
        }

        expect("loading rejects an ambient transaction on the view's data source") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val load: LoadGroupView = SqliteGroupViews(database.jdbc())

            database.transactions().executeWithoutResult {
                shouldThrow<IllegalStateException> { load.load(groupId) }.message shouldBe
                    "Loading a Group view requires a fresh SQLite read outside an ambient transaction"
            }
        }

        expect("loading also rejects an ambient transaction on an independent data source") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val load: LoadGroupView = SqliteGroupViews(database.jdbc())

            database.transactions(database.newDataSource()).executeWithoutResult {
                shouldThrow<IllegalStateException> { load.load(groupId) }.message shouldBe
                    "Loading a Group view requires a fresh SQLite read outside an ambient transaction"
            }
        }
    })
