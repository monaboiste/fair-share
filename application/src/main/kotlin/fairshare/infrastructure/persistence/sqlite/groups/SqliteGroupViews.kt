package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.groups.commands.GroupReadModelProjector
import fairshare.application.groups.queries.GroupView
import fairshare.application.groups.queries.LoadGroupView
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupEvent
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.infrastructure.persistence.sqlite.requireSqliteDataSource
import fairshare.infrastructure.persistence.sqlite.requireWritableTransaction
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.sql.ResultSet

internal class SqliteGroupViews(private val jdbc: NamedParameterJdbcTemplate) :
    GroupReadModelProjector,
    LoadGroupView {
    private val dataSource = jdbc.requireSqliteDataSource()

    override fun project(groupId: GroupId, revision: StreamRevision, events: List<GroupEvent>) {
        requireWritableTransaction(dataSource)
        val event = checkNotNull(events.singleOrNull()) { "Group projection requires one event" }

        val key = mapOf("groupId" to groupId.value, "revision" to revision.value)

        val rows = when (event) {
            is GroupEstablished -> jdbc.update(
                SqliteGroupQueries.INSERT,
                key + mapOf(
                    "displayName" to event.displayName.value,
                    "settlementCurrency" to event.settlementCurrency.code,
                ),
            )

            is SettlementCurrencyChanged -> jdbc.update(
                SqliteGroupQueries.CHANGE_CURRENCY,
                key + ("settlementCurrency" to event.settlementCurrency.code),
            )
        }
        check(rows == 1) {
            "Expected to project one Group view for ${groupId.value} at revision ${revision.value}"
        }
    }

    override fun load(groupId: GroupId): GroupView? {
        check(!TransactionSynchronizationManager.isActualTransactionActive()) {
            "Loading a Group view requires a fresh SQLite read outside an ambient transaction"
        }
        return jdbc.queryForObject(SqliteGroupQueries.LOAD, mapOf("groupId" to groupId.value)) { row, _ ->
            readView(groupId, row)
        }
    }

    private fun readView(groupId: GroupId, row: ResultSet): GroupView? {
        val streamRevision = row.readRevision("stream_revision")
        val viewRevision = row.readRevision("view_revision")
        check(viewRevision == streamRevision) {
            "Inconsistent Group ${groupId.value}: stream revision $streamRevision, view revision $viewRevision"
        }
        val revision = viewRevision ?: return null
        val data = checkNotNull(row.getString("data")) { "Missing data in persisted Group view" }
        return GroupView(groupId, StreamRevision(revision), data)
    }

    private fun ResultSet.readRevision(column: String): Long? {
        val revision = getLong(column)
        return if (wasNull()) null else revision
    }
}
