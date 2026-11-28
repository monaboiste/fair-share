package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.application.groups.GroupView
import fairshare.application.queries.ports.LoadGroupView
import fairshare.domain.groups.GroupDisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.sqlite.requireWritableTransaction
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.sql.ResultSet
import javax.sql.DataSource

internal class SqliteGroupViews(private val dataSource: DataSource) :
    SaveGroupView,
    LoadGroupView {
    private val jdbc = NamedParameterJdbcTemplate(dataSource)

    override fun save(result: GroupResult) {
        requireWritableTransaction(dataSource)
        val view = result.view
        val parameters = mapOf(
            "groupId" to view.groupId.value.toString(),
            "revision" to result.revision.value,
            "displayName" to view.displayName.value,
            "settlementCurrency" to view.settlementCurrency.code,
        )
        check(jdbc.update(SAVE, parameters) == 1) { "Expected to replace exactly one Group view" }
    }

    override fun load(groupId: GroupId): GroupResult? {
        check(!TransactionSynchronizationManager.isActualTransactionActive()) {
            "Loading a Group view requires a fresh SQLite read outside an ambient transaction"
        }
        return jdbc.queryForObject(LOAD, mapOf("groupId" to groupId.value.toString())) { row, _ ->
            readView(groupId, row)
        }
    }

    private fun readView(groupId: GroupId, row: ResultSet): GroupResult? {
        val streamRevision = row.readRevision("stream_revision")
        val viewRevision = row.readRevision("view_revision")
        check(viewRevision == streamRevision) {
            "Inconsistent Group ${groupId.value}: stream revision $streamRevision, view revision $viewRevision"
        }
        val revision = viewRevision ?: return null
        val name = GroupDisplayName.of(row.requiredText("display_name"))
        val currency = Currency.of(row.requiredText("currency"))
        return GroupResult(GroupView(groupId, name, currency), GroupRevision(revision))
    }

    private fun ResultSet.readRevision(column: String): Long? {
        val revision = getLong(column)
        return if (wasNull()) null else revision
    }

    private fun ResultSet.requiredText(column: String): String =
        checkNotNull(getString(column)) { "Missing $column in persisted Group view" }

    private companion object {
        const val SAVE = """
            INSERT INTO group_view (group_id, revision, display_name, settlement_currency)
            VALUES (:groupId, :revision, :displayName, :settlementCurrency)
            ON CONFLICT (group_id) DO UPDATE SET
                revision = excluded.revision,
                display_name = excluded.display_name,
                settlement_currency = excluded.settlement_currency
        """

        const val LOAD = """
            SELECT s.revision AS stream_revision, v.revision AS view_revision,
                   v.display_name, v.settlement_currency AS currency
            FROM (SELECT :groupId AS id) AS requested
            LEFT JOIN event_stream s ON s.stream_id = requested.id
            LEFT JOIN group_view v ON v.group_id = requested.id
        """
    }
}
