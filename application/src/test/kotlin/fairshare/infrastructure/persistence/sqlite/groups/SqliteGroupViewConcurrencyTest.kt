package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.groups.queries.GroupView
import fairshare.application.groups.queries.LoadGroupView
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.persistence.sqlite.PausedSnapshotDataSource
import fairshare.infrastructure.persistence.sqlite.TestSqliteDatabase
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe

class SqliteGroupViewConcurrencyTest :
    ExpectSpec({
        expect("an in-flight read keeps its complete snapshot while an independent writer commits a newer revision") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val jdbc = database.jdbc()
            val transactions = database.transactions()
            val groupId = GroupId.random()

            val firstData = """{"settlementCurrency":"PLN"}"""
            val nextData = """{"settlementCurrency":"EUR"}"""

            transactions.executeWithoutResult {
                jdbc.insertGroupStream(groupId, revision = 1)
                jdbc.insertGroupView(groupId, firstData, revision = 1)
            }

            val readerSource = PausedSnapshotDataSource(database.newDataSource())
            val load: LoadGroupView = SqliteGroupViews(database.jdbc(readerSource))

            val inFlight = readerSource.readAcrossCommit(
                read = { load.load(groupId) },
            ) { pauseReaderAtFirstRow ->
                transactions.executeWithoutResult {
                    jdbc.update(
                        """
                        UPDATE event_stream
                        SET revision = 2, last_sequence = 2
                        WHERE stream_id = :groupId
                        """.trimIndent(),
                        mapOf("groupId" to groupId.value),
                    ) shouldBe 1

                    pauseReaderAtFirstRow()

                    jdbc.update(
                        """
                        UPDATE group_view
                        SET data = :data, revision = 2
                        WHERE group_id = :groupId
                        """.trimIndent(),
                        mapOf("data" to nextData, "groupId" to groupId.value),
                    ) shouldBe 1
                }
            }

            inFlight shouldBe GroupView(groupId, StreamRevision(1), firstData)
            readerSource.queryCount shouldBe 1
            load.load(groupId) shouldBe GroupView(groupId, StreamRevision(2), nextData)
        }
    })
