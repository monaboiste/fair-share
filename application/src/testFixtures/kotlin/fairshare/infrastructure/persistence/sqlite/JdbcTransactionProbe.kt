package fairshare.infrastructure.persistence.sqlite

import org.springframework.jdbc.datasource.DelegatingDataSource
import java.sql.Connection
import javax.sql.DataSource

internal class JdbcTransactionProbe(
    private val source: DataSource,
    private val afterCommitFailure: Throwable? = null,
    private val rollbackFailure: Throwable? = null,
    private val beforeCommitFailure: Throwable? = null,
) : DelegatingDataSource(source) {
    private val operations = mutableListOf<String>()
    val calls: List<String> get() = operations.toList()

    override fun getConnection(): Connection {
        val connection = source.connection
        operations += "open"
        return object : Connection by connection {
            override fun setAutoCommit(autoCommit: Boolean) {
                operations += "autoCommit=$autoCommit"
                connection.autoCommit = autoCommit
            }

            override fun commit() {
                operations += "commit"
                beforeCommitFailure?.let { throw it }
                connection.commit()
                afterCommitFailure?.let { throw it }
            }

            override fun rollback() {
                operations += "rollback"
                rollbackFailure?.let { throw it }
                connection.rollback()
            }

            override fun close() {
                operations += "close"
                connection.close()
            }
        }
    }
}
