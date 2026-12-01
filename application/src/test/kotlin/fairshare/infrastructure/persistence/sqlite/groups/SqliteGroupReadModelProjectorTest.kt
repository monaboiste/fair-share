package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.sqlite.TestSqliteDatabase
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.sqlite.SQLiteErrorCode
import org.sqlite.SQLiteException

class SqliteGroupReadModelProjectorTest :
    ExpectSpec({
        val groupId = GroupId.random()
        val established = GroupEstablished(DisplayName("  Zażółć 🚲 \"trip\" \\route\n\t  "), Currency("PLN"))
        val currencyChange = SettlementCurrencyChanged(Currency("EUR"))
        val revision = StreamRevision(7)

        expect("establishment stores the complete JSON document at the assigned revision without changing the name") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val projector: GroupReadModelProjector = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId, revision = revision.value)

            database.transactions().executeWithoutResult {
                projector.project(groupId, revision, listOf(established))
            }

            val row = jdbc.persistedViews().single()
            row.groupId shouldBe groupId.value
            row.revision shouldBe revision.value
            groupViewJson.readTree(row.data) shouldBe groupViewDocument(groupId, established)
        }

        mapOf(
            "an empty batch" to emptyList(),
            "a currency change" to listOf(currencyChange),
            "establishment followed by a currency change" to listOf(established, currencyChange),
            "two establishment events" to listOf(established, established),
        ).forEach { (description, events) ->
            expect("projection rejects $description without writing a view") {
                val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
                val jdbc = database.jdbc()
                val projector: GroupReadModelProjector = SqliteGroupViews(jdbc)
                jdbc.insertGroupStream(groupId, revision = revision.value)

                database.transactions().executeWithoutResult {
                    shouldThrow<IllegalStateException> {
                        projector.project(groupId, revision, events)
                    }.message shouldBe "Group projection requires a single GroupEstablished event"
                }

                jdbc.persistedViews().shouldBeEmpty()
            }
        }

        expect("a duplicate establishment fails instead of overwriting the existing view") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val projector: GroupReadModelProjector = SqliteGroupViews(jdbc)
            val originalData = """{ "displayName": "Existing view" }"""
            jdbc.insertGroupStream(groupId, revision = revision.value)
            jdbc.insertGroupView(groupId, originalData, revision = revision.value)

            val failure = shouldThrow<DataAccessException> {
                database.transactions().executeWithoutResult {
                    projector.project(groupId, revision, listOf(established))
                }
            }

            failure.mostSpecificCause.shouldBeInstanceOf<SQLiteException>().resultCode shouldBe
                SQLiteErrorCode.SQLITE_CONSTRAINT_PRIMARYKEY
            jdbc.persistedViews() shouldBe listOf(PersistedGroupView(groupId.value, revision.value, originalData))
        }

        expect("an insert suppressed by SQLite is a projection failure") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val projector: GroupReadModelProjector = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId, revision = revision.value)
            database.executeSql(
                "CREATE TRIGGER suppress_view BEFORE INSERT ON group_view BEGIN SELECT RAISE(IGNORE); END",
            )

            shouldThrow<IllegalStateException> {
                database.transactions().executeWithoutResult {
                    projector.project(groupId, revision, listOf(established))
                }
            }.message shouldBe "Expected to insert exactly one Group view"
            jdbc.persistedViews().shouldBeEmpty()
        }

        expect("projection requires an active transaction") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val projector: GroupReadModelProjector = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId, revision = revision.value)

            shouldThrow<IllegalStateException> {
                projector.project(groupId, revision, listOf(established))
            }.message shouldBe "SQLite writes require an active transaction"
            jdbc.persistedViews().shouldBeEmpty()
        }

        expect("a transaction on an independent data source cannot authorize projection") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val projector: GroupReadModelProjector = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId, revision = revision.value)

            database.transactions(database.newDataSource()).executeWithoutResult {
                shouldThrow<IllegalStateException> {
                    projector.project(groupId, revision, listOf(established))
                }.message shouldBe "SQLite writes require a transaction-bound connection for the data source"
            }

            jdbc.persistedViews().shouldBeEmpty()
        }

        expect("a read-only transaction cannot authorize projection") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val projector: GroupReadModelProjector = SqliteGroupViews(jdbc)
            jdbc.insertGroupStream(groupId, revision = revision.value)
            val readOnly = database.transactions().apply { isReadOnly = true }

            readOnly.executeWithoutResult {
                shouldThrow<IllegalStateException> {
                    projector.project(groupId, revision, listOf(established))
                }.message shouldBe "SQLite writes require a writable transaction"
            }

            jdbc.persistedViews().shouldBeEmpty()
        }
    })

private data class PersistedGroupView(val groupId: String, val revision: Long, val data: String)

private fun NamedParameterJdbcTemplate.persistedViews(): List<PersistedGroupView> =
    jdbcTemplate.query("SELECT group_id, revision, data FROM group_view") { row, _ ->
        PersistedGroupView(row.getString("group_id"), row.getLong("revision"), row.getString("data"))
    }
