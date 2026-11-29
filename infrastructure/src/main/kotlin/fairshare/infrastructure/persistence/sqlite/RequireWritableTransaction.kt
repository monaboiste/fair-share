package fairshare.infrastructure.persistence.sqlite

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.ConnectionHolder
import org.springframework.transaction.support.TransactionSynchronizationManager
import javax.sql.DataSource

internal fun NamedParameterJdbcTemplate.requireSqliteDataSource(): DataSource =
    requireNotNull(jdbcTemplate.dataSource) { "SQLite persistence requires a data source" }

/** Checks transaction participation without acquiring a connection or executing SQL. */
internal fun requireWritableTransaction(dataSource: DataSource) {
    check(TransactionSynchronizationManager.isActualTransactionActive()) {
        "SQLite writes require an active transaction"
    }
    check(!TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
        "SQLite writes require a writable transaction"
    }
    val holder = TransactionSynchronizationManager.getResource(dataSource) as? ConnectionHolder
    // Spring can also synchronize an auto-commit connection for a different data source.
    check(holder?.connectionHandle != null && !holder.connection.autoCommit) {
        "SQLite writes require a transaction-bound connection for the data source"
    }
}
