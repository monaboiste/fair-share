package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.commands.ports.SaveGroupView
import fairshare.application.groups.GroupResult
import fairshare.application.groups.GroupRevision
import fairshare.application.queries.ports.LoadGroupView
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupId
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.sqlite.requireSqliteDataSource
import fairshare.infrastructure.persistence.sqlite.requireWritableTransaction
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.sql.ResultSet

internal class SqliteGroupViews(private val jdbc: NamedParameterJdbcTemplate) :
    SaveGroupView,
    LoadGroupView {
    private val dataSource = jdbc.requireSqliteDataSource()

    override fun save(result: GroupResult) {
        requireWritableTransaction(dataSource)
        val parameters = mapOf(
            "groupId" to result.groupId.value,
            "revision" to result.revision.value,
            "displayName" to result.displayName.value,
            "settlementCurrency" to result.settlementCurrency.code,
        )
        check(jdbc.update(SqliteGroupQueries.SAVE, parameters) == 1) { "Expected to replace exactly one Group view" }
    }

    override fun load(groupId: GroupId): GroupResult? {
        check(!TransactionSynchronizationManager.isActualTransactionActive()) {
            "Loading a Group view requires a fresh SQLite read outside an ambient transaction"
        }
        return jdbc.queryForObject(SqliteGroupQueries.LOAD, mapOf("groupId" to groupId.value)) { row, _ ->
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
        val name = DisplayName(row.requiredText("display_name"))
        val currency = Currency.of(row.requiredText("currency"))
        return GroupResult(groupId, name, currency, GroupRevision(revision))
    }

    private fun ResultSet.readRevision(column: String): Long? {
        val revision = getLong(column)
        return if (wasNull()) null else revision
    }

    private fun ResultSet.requiredText(column: String): String =
        checkNotNull(getString(column)) { "Missing $column in persisted Group view" }
}
